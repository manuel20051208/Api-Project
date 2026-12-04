package com.apiproject.services.search;

import com.apiproject.DTOs.Professional.NearbyProfessionalSearchResponseDTO;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Datos aislados en el Pacifico sur y rollback al acabar cada prueba. */
@SpringBootTest
@Transactional
class NearbyProfessionalSearchIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NearbyProfessionalSearchService service;
    @Autowired private ProfessionalVectorStoreStatus vectorStatus;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter security;
    private long nearId;
    private long farId;
    private long otherId;

    @BeforeEach
    void setUp() {
        nearId = profile("electric", "Electrico", "ELECTRICIDAD", -45, -130, true, 10);
        farId = profile("air", "Tecnico en aire acondicionado", "REFRIGERACION", -45.03, -130, false, 2);
        otherId = profile("plumber", "Plomero", "PLOMERIA", -45.5, -130, false, 20);
        service(nearId, "Arreglar aire", "Instalacion y reparacion de aires");
        service(farId, "Mantenimiento de aire", null);
        long client = client("customer");
        long hire = jdbc.queryForObject("INSERT INTO service_hires (profile_id, client_id, description, status) "
                + "VALUES (?, ?, 'aire', 'COMPLETED') RETURNING id", Long.class, farId, client);
        jdbc.update("INSERT INTO service_hire_reviews (hire_id, profile_id, client_id, rating) VALUES (?, ?, ?, 5)",
                hire, farId, client);
    }

    private long client(String name) {
        return jdbc.queryForObject("INSERT INTO clients (full_name, email, username, password) "
                + "VALUES (?, ?, ?, 'x') RETURNING id", Long.class,
                name, name + "-prof-search@test.local", name + "-prof-search");
    }

    /** V29: el profesional es un ADMIN con SERVICIOS; la ubicacion es la de su cuenta. */
    private long profile(String owner, String headline, String category, double lat, double lng,
                         boolean available, double serviceRadius) {
        long adminId = jdbc.queryForObject("""
                INSERT INTO users (full_name, email, password, business_name, latitude, longitude, store_enabled, services_enabled)
                VALUES (?, ?, 'x', ?, ?, ?, FALSE, TRUE) RETURNING id
                """, Long.class, owner, owner + "-prof-search@test.local", owner, lat, lng);
        return jdbc.queryForObject("""
                INSERT INTO professional_profiles (admin_id, display_name, headline, category, skills,
                    available, service_radius_km)
                VALUES (?, ?, ?, ?, 'aire, reparacion', ?, ?) RETURNING id
                """, Long.class, adminId, owner, headline, category, available, serviceRadius);
    }

    /** Un servicio del catalogo del admin dueno del perfil (services_offered). */
    private void service(long profileId, String title, String description) {
        jdbc.update("""
                INSERT INTO services_offered (user_id, name_of_service, value_of_service, description_of_service)
                SELECT admin_id, ?, 50000, ? FROM professional_profiles WHERE id = ?
                """, title, description, profileId);
    }

    @Test
    void textoRadioFiltrosYConfianza() {
        // Modo TEXT: sin pgvector (local) o sin proveedor de embeddings (CI). La semantica se prueba en
        // ProfessionalSemanticSearchTest.
        vectorStatus.refresh();
        assumeFalse(vectorStatus.semanticEnabled(), "con pgvector + proveedor la busqueda es HYBRID");
        NearbyProfessionalSearchResponseDTO result = service.search(" arreglar aire ", -45.0, -130.0,
                10.0, null, null, null, null);
        assertEquals("TEXT", result.mode());
        assertEquals("arreglar aire", result.query());
        assertEquals(List.of(nearId, farId), result.results().stream().map(r -> r.profileId()).toList());
        assertEquals(1, result.results().get(1).ratingCount());
        assertEquals(1, result.results().get(1).completedJobs());
        assertFalse(result.results().get(1).withinServiceArea());
        assertEquals(1, result.results().getFirst().services().size());
        assertEquals(List.of(nearId), service.search("aire", -45.0, -130.0, 1.0, null, null, null, null)
                .results().stream().map(r -> r.profileId()).toList());
        assertEquals(List.of(farId), service.search("aire", -45.0, -130.0, 10.0, null,
                "refrigeracion", null, null).results().stream().map(r -> r.profileId()).toList());
        assertEquals(List.of(nearId), service.search("aire", -45.0, -130.0, 10.0, null,
                null, true, null).results().stream().map(r -> r.profileId()).toList());
        assertEquals(List.of(farId), service.search("aire", -45.0, -130.0, 10.0, null,
                null, null, 4.5).results().stream().map(r -> r.profileId()).toList());
    }

    @Test
    void sinTexto_listaTodosLosCercanosPorDistanciaYConfianza() {
        NearbyProfessionalSearchResponseDTO result = service.search(null, -45.0, -130.0, 10.0, null, null, null, null);
        assertEquals("NEARBY", result.mode());
        assertNull(result.query());
        assertEquals(List.of(nearId, farId), result.results().stream().map(r -> r.profileId()).toList());
        assertTrue(result.results().stream().allMatch(r -> "NEARBY".equals(r.matchedBy())));
        assertEquals(List.of(nearId, farId, otherId), service.search("  ", -45.0, -130.0, 100.0, null, null, null, null)
                .results().stream().map(r -> r.profileId()).toList());
        assertEquals(List.of(otherId), service.search(null, -45.0, -130.0, 100.0, null, "plomeria", null, null)
                .results().stream().map(r -> r.profileId()).toList());
        assertEquals(List.of(nearId), service.search(null, -45.0, -130.0, 100.0, 1, null, null, null)
                .results().stream().map(r -> r.profileId()).toList());
    }

    @Test
    void endpointPublicoYErroresDeParametros() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        assertEquals(200, mvc.perform(get("/api/professionals/nearby").param("q", "aire")
                .param("lat", "-45").param("lng", "-130")).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/professionals/nearby")
                .param("lat", "-45").param("lng", "-130")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/professionals/nearby").param("q", "a")
                .param("lat", "-45").param("lng", "-130")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/professionals/nearby").param("q", "aire")
                .param("lat", "-45").param("lng", "-130").param("radiusKm", "101"))
                .andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/professionals/nearby").param("q", "aire")
                .param("lat", "-45").param("lng", "-130").param("minRating", "0"))
                .andReturn().getResponse().getStatus());
        assertThrows(ResponseStatusException.class,
                () -> service.search("aire", -45.0, -130.0, null, 26, null, null, null));
    }

    @Test
    void confianzaVerificadaDesempataProfesionalesIgualmenteCercanos() {
        long trusted = profile("trusted", "Electrico", "ELECTRICIDAD", -45, -130, true, 10);
        service(trusted, "Arreglar aire", null);
        long customer = client("many-hires");
        jdbc.update("""
                WITH hires AS (
                    INSERT INTO service_hires (profile_id, client_id, description, status)
                    SELECT ?, ?, 'aire', 'COMPLETED' FROM generate_series(1, 20) RETURNING id
                ) INSERT INTO service_hire_reviews (hire_id, profile_id, client_id, rating)
                  SELECT id, ?, ?, 5 FROM hires
                """, trusted, customer, trusted, customer);

        var results = service.search("aire", -45.0, -130.0, 1.0, null, null, null, null).results();
        assertEquals(trusted, results.getFirst().profileId());
        assertEquals(20, results.getFirst().ratingCount());
        assertEquals(nearId, results.get(1).profileId());
    }
}
