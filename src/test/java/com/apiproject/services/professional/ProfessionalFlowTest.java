package com.apiproject.services.professional;

import com.apiproject.DTOs.Admin.BusinessModulesRequestDTO;
import com.apiproject.DTOs.Professional.*;
import com.apiproject.config.CacheConstants;
import com.apiproject.enums.HireStatus;
import com.apiproject.security.JwtService;
import com.apiproject.services.admin.UserService;
import com.apiproject.services.professional.ServiceHireService.Party;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.CacheManager;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** V29: el profesional es un ADMIN (negocio con el modulo SERVICIOS) y quien contrata un CLIENT. */
@SpringBootTest
@Transactional
class ProfessionalFlowTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfessionalProfileService profiles;
    @Autowired ProfessionalDashboardService dashboard;
    @Autowired ServiceHireService hires;
    @Autowired ProfessionalTrustService trust;
    @Autowired UserService users;
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    @Autowired JwtService jwt;
    @Autowired CacheManager cacheManager;
    long professional;
    long otherAdmin;
    long client;
    long outsider;
    long profileId;

    @BeforeEach
    void seed() {
        cacheManager.getCache(CacheConstants.PROFESSIONAL_PLATFORM_STATS).clear();
        professional = admin("Profesional", "Aires del Norte", true);
        otherAdmin = admin("Otro", "Otra tienda", false);
        client = client("Cliente", false);
        outsider = client("Ajeno", false);
        profileId = profiles.upsert(professional, profileRequest()).profile().id();
    }

    private long admin(String name, String business, boolean verified) {
        String email = UUID.randomUUID() + "@test.local";
        return jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,email_verified,business_name,phone,profile_photo_url,latitude,longitude,store_address)
                VALUES (?,?,?,?,?,3001234567,'https://x.test/foto.jpg',10,-74,'Calle 1') RETURNING id
                """, Long.class, name, email, "x", verified, business);
    }

    private long client(String name, boolean verified) {
        String email = UUID.randomUUID() + "@test.local";
        return jdbc.queryForObject("INSERT INTO clients (full_name,email,username,password,email_verified) VALUES (?,?,?,?,?) RETURNING id",
                Long.class, name, email, email, "x", verified);
    }

    private ProfessionalProfileRequestDTO profileRequest() {
        return new ProfessionalProfileRequestDTO(null, " Aire ", null, " refrigeracion ",
                List.of(" Aire ", "aire", " Frío "), 5, null, null, null, null, null, null);
    }

    private HireRequestDTO hireRequest() {
        return new HireRequestDTO(null, "Reparar aire", null, null, null, null, null);
    }

    @Test
    void upsertReusaLaCuentaDelAdminYActivaElModulo() {
        ProfessionalProfileDTO first = profiles.mine(professional);
        assertEquals(professional, first.adminId());
        assertEquals("Aires del Norte", first.displayName()); // sin displayName = nombre del negocio
        assertEquals("https://x.test/foto.jpg", first.photo());
        assertEquals("3001234567", first.phone());
        assertEquals("Calle 1", first.address());
        assertEquals(0, first.latitude().compareTo(BigDecimal.TEN));
        assertEquals("REFRIGERACION", first.category());
        assertEquals(List.of("Aire", "Frío"), first.skills());
        assertEquals(0, first.serviceRadiusKm().compareTo(BigDecimal.TEN));
        assertTrue(first.available());
        assertTrue(users.getUserAdmin(professional).servicesEnabled());
        assertTrue(users.getUserAdmin(professional).storeEnabled());

        // DELETE /me = apagar SERVICIOS; con la tienda apagada no se puede
        profiles.deactivate(professional);
        assertFalse(profiles.mine(professional).active());
        assertFalse(users.getUserAdmin(professional).servicesEnabled());
        assertFalse(profiles.upsert(professional, profileRequest()).created());
        assertTrue(profiles.mine(professional).active());
        users.updateBusinessModules(professional, new BusinessModulesRequestDTO(false, true));
        conflict(() -> profiles.deactivate(professional));

        // los modulos encienden/apagan el perfil sin borrarlo
        users.updateBusinessModules(professional, new BusinessModulesRequestDTO(true, false));
        assertFalse(profiles.mine(professional).active());
        notFound(() -> profiles.publicProfile(profileId));
        users.updateBusinessModules(professional, new BusinessModulesRequestDTO(true, true));
        assertTrue(profiles.mine(professional).active());
        badRequest(() -> users.updateBusinessModules(professional, new BusinessModulesRequestDTO(false, false)));
        badRequest(() -> users.updateBusinessModules(professional, new BusinessModulesRequestDTO(null, true)));
    }

    @Test
    void sinUbicacionNoHayPerfilYLaDelRequestActualizaLaDelNegocio() {
        jdbc.update("UPDATE users SET latitude=NULL, longitude=NULL WHERE id=?", otherAdmin);
        badRequest(() -> profiles.upsert(otherAdmin, profileRequest()));
        ProfessionalProfileDTO created = profiles.upsert(otherAdmin, new ProfessionalProfileRequestDTO("Pepe", "Plomero", null, "hogar",
                null, null, null, "Calle 9", new BigDecimal("11"), new BigDecimal("-74.8"), null, null)).profile();
        assertEquals("Pepe", created.displayName());
        assertEquals(0, created.latitude().compareTo(new BigDecimal("11")));
        assertEquals("Calle 9", users.getUserAdmin(otherAdmin).address());
    }

    @Test
    void serviciosSonElCatalogoDeLaTienda() {
        ProfessionalOfferingDTO offering = profiles.createOffering(professional,
                new ProfessionalOfferingRequestDTO("Mantenimiento", "Limpieza y gas", new BigDecimal("80000"), "VISIT"));
        // el mismo registro es el de /api/services (services_offered)
        assertEquals("Mantenimiento", jdbc.queryForObject("SELECT name_of_service FROM services_offered WHERE id=?", String.class, offering.id()));
        assertEquals(List.of(offering), profiles.mine(professional).services());
        notFound(() -> profiles.updateOffering(otherAdmin, offering.id(),
                new ProfessionalOfferingRequestDTO("X", null, BigDecimal.ONE, null)));
        profiles.deactivateOffering(professional, offering.id());
        assertTrue(profiles.mine(professional).services().isEmpty());
    }

    @Test
    void flujoYTransicionesInvalidas() {
        HireDTO pending = hires.create(client, profileId, hireRequest());
        assertEquals("PENDING", pending.status());
        assertEquals("Aires del Norte", pending.professionalName());
        conflict(() -> hires.complete(professional, pending.id()));
        notFound(() -> hires.get(Party.client(outsider), pending.id()));
        notFound(() -> hires.get(Party.admin(otherAdmin), pending.id()));
        assertEquals(pending.id(), hires.get(Party.admin(professional), pending.id()).id());
        notFound(() -> hires.decide(otherAdmin, pending.id(), HireStatus.ACCEPTED, null));
        conflict(() -> hires.review(client, pending.id(), new HireReviewRequestDTO(5, "Bien")));
        assertEquals("ACCEPTED", hires.decide(professional, pending.id(), HireStatus.ACCEPTED,
                new HireDecisionDTO(new BigDecimal("90000"), "Listo")).status());
        conflict(() -> hires.decide(professional, pending.id(), HireStatus.REJECTED, null));
        assertEquals("COMPLETED", hires.complete(professional, pending.id()).status());
        conflict(() -> hires.complete(professional, pending.id()));
        conflict(() -> hires.cancel(Party.client(client), pending.id(), null));
        assertEquals(5, hires.review(client, pending.id(), new HireReviewRequestDTO(5, "Bien")).rating());
        conflict(() -> hires.review(client, pending.id(), new HireReviewRequestDTO(4, "Otra")));
        notFound(() -> hires.review(outsider, pending.id(), new HireReviewRequestDTO(5, null)));

        HireDTO rejected = hires.create(client, profileId, hireRequest());
        hires.decide(professional, rejected.id(), HireStatus.REJECTED, null);
        conflict(() -> hires.complete(professional, rejected.id()));
        conflict(() -> hires.cancel(Party.client(client), rejected.id(), null));
        HireDTO cancelled = hires.create(client, profileId, hireRequest());
        assertEquals("PROFESSIONAL", hires.cancel(Party.admin(professional), cancelled.id(), null).cancelledBy());
        conflict(() -> hires.decide(professional, cancelled.id(), HireStatus.ACCEPTED, null));
        conflict(() -> hires.cancel(Party.client(client), cancelled.id(), null));
    }

    @Test
    void confianzaYDashboardSobreDatosConocidos() {
        long service = profiles.createOffering(professional,
                new ProfessionalOfferingRequestDTO("Mantenimiento", null, new BigDecimal("80000"), "VISIT")).id();
        for (int rating : new int[]{5,5,4,3}) {
            long h = hires.create(client, profileId, new HireRequestDTO(service, "Reparar aire", null, null, null, null, null)).id();
            hires.decide(professional, h, HireStatus.ACCEPTED, new HireDecisionDTO(new BigDecimal("100000"), null));
            hires.complete(professional, h);
            hires.review(client, h, new HireReviewRequestDTO(rating, null));
        }
        long rejected = hires.create(client, profileId, hireRequest()).id();
        hires.decide(professional, rejected, HireStatus.REJECTED, null);
        long cancelled = hires.create(client, profileId, hireRequest()).id();
        hires.cancel(Party.client(client), cancelled, null);
        ProfessionalTrustDTO stats = trust.forProfile(profileId);
        assertEquals(4.25, stats.ratingAverage());
        assertEquals(2L, stats.ratingDistribution().get(5));
        assertEquals(1L, stats.ratingDistribution().get(4));
        assertEquals(1L, stats.ratingDistribution().get(3));
        assertEquals(4, stats.completedJobs());
        assertEquals(6, stats.totalHires());
        assertEquals(1, stats.uniqueClients());
        assertEquals(1, stats.repeatClients());
        assertEquals(0.8, stats.acceptanceRate());
        assertEquals(1.0, stats.completionRate());
        assertEquals(0.17, stats.cancellationRate());
        assertTrue(stats.badges().contains("VERIFIED_EMAIL")); // correo verificado de la cuenta del admin
        assertTrue(stats.badges().contains("EXPERIENCED"));
        assertEquals(75, stats.trustScore());
        PlatformTrustStatsDTO platform = trust.platform();
        assertTrue(platform.activeProfessionals() >= 1);
        assertTrue(platform.completedJobs() >= 4);
        assertTrue(platform.topCategories().stream().anyMatch(c -> c.category().equals("REFRIGERACION")));

        ProfessionalDashboardDTO d = dashboard.dashboard(professional, null, null);
        assertEquals(LocalDate.now(), d.to());
        assertEquals(30, d.series().size());
        assertEquals(6, d.totalHires());
        assertEquals(4L, d.hiresByStatus().get("COMPLETED"));
        assertEquals(1L, d.hiresByStatus().get("REJECTED"));
        assertEquals(1L, d.hiresByStatus().get("CANCELLED"));
        assertEquals(0L, d.hiresByStatus().get("PENDING"));
        assertEquals(4, d.completedJobs());
        assertEquals(0, new BigDecimal("400000").compareTo(d.revenue()));
        assertEquals(0, new BigDecimal("100000").compareTo(d.averageTicket()));
        assertEquals(6, d.series().getLast().hires());
        assertEquals(4, d.series().getLast().completed());
        assertEquals(1, d.topServices().size());
        assertEquals(service, d.topServices().getFirst().serviceId());
        assertEquals(4, d.topServices().getFirst().hires());
        assertEquals(75, d.trustScore());
        badRequest(() -> dashboard.dashboard(professional, LocalDate.now(), LocalDate.now().minusDays(1)));
    }

    @Test
    void seguridadYAccesoPublico() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        String clientToken = jwt.generateClientToken(client, "client@test.local", "CLIENT");
        String adminToken = jwt.generateAdminToken(professional, "admin@test.local", "ADMIN");
        assertEquals(200, mvc.perform(get("/api/professionals/" + profileId)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/professionals/stats")).andReturn().getResponse().getStatus());
        assertEquals(401, mvc.perform(get("/api/hires/my")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + clientToken).param("status", "WHAT")).andReturn().getResponse().getStatus());
        // perfil de servicios, incoming y dashboard: ADMIN
        assertEquals(200, mvc.perform(get("/api/professionals/me").header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/professionals/me").header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/hires/incoming").header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/hires/incoming").header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/professionals/me/dashboard").header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        // contratar: solo CLIENT
        assertEquals(403, mvc.perform(post("/api/professionals/" + profileId + "/hires").header("Authorization", "Bearer " + adminToken)
                .contentType("application/json").content("{\"description\":\"x\"}")).andReturn().getResponse().getStatus());
        // el detalle lo ven las dos partes; aceptar es del ADMIN
        long hire = hires.create(client, profileId, hireRequest()).id();
        assertEquals(200, mvc.perform(get("/api/hires/" + hire).header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/hires/" + hire).header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(post("/api/hires/" + hire + "/accept").header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
    }

    private void conflict(org.junit.jupiter.api.function.Executable action) { assertEquals(409, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
    private void notFound(org.junit.jupiter.api.function.Executable action) { assertEquals(404, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
    private void badRequest(org.junit.jupiter.api.function.Executable action) { assertEquals(400, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
}
