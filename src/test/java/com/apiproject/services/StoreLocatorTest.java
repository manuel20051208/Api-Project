package com.apiproject.services;

import com.apiproject.DTOs.Admin.UpdateStoreLocationRequestDTO;
import com.apiproject.DTOs.Admin.UserResponseDTO;
import com.apiproject.DTOs.General.NearbyStoreDTO;
import com.apiproject.repositories.general.ProductRepository;
import com.apiproject.security.JwtService;
import com.apiproject.services.admin.UserService;
import com.apiproject.services.general.StoreLocatorService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * V17: vendedores cercanos. Corre contra el Postgres real; @Transactional revierte todo.
 * Coordenadas en un punto del oceano Pacifico sur (-45, -130) para no chocar con datos reales:
 *   A en el centro (con 2 productos activos y 1 inactivo), B a ~3,3 km, C a ~55 km.
 */
@SpringBootTest
@Transactional
class StoreLocatorTest {

    private static final double LAT = -45.0;
    private static final double LNG = -130.0;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private StoreLocatorService storeLocatorService;
    @Autowired private UserService userService;
    @Autowired private ProductRepository productRepository;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JwtService jwtService;

    private long storeA;
    private long storeB;
    private long storeC;

    @BeforeEach
    void seed() {
        storeA = store("geo-a@test.local", "Tienda A", LAT, LNG);
        storeB = store("geo-b@test.local", "Tienda B", LAT + 0.03, LNG);   // ~3,3 km al norte
        storeC = store("geo-c@test.local", "Tienda C", LAT + 0.5, LNG);    // ~55 km al norte
        jdbc.update("INSERT INTO products (name, price, stock, category, active, id_users) VALUES ('P1', 10, 1, 'X', true, ?)", storeA);
        jdbc.update("INSERT INTO products (name, price, stock, category, active, id_users) VALUES ('P2', 10, 1, 'X', false, ?)", storeA);
        jdbc.update("""
                INSERT INTO secondhand_product (name, price, stock, category, active, time_of_use, level_of_secondhand_product, id_users)
                VALUES ('SH1', 10, 1, 'X', true, now(), 1, ?)
                """, storeA);
    }

    private long store(String email, String name, double lat, double lng) {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password, business_name, latitude, longitude, store_address)
                VALUES (?, 'x', ?, ?, ?, 'Calle falsa 123') RETURNING id
                """, Long.class, email, name, lat, lng);
    }

    @Test
    void tiendaApagada_noSaleEnElMapaNiEnElCatalogo() {
        // V29: el admin solo tiene SERVICIOS -> su tienda y productos no se muestran
        jdbc.update("UPDATE users SET store_enabled = FALSE, services_enabled = TRUE WHERE id = ?", storeA);
        assertEquals(List.of(storeB), storeLocatorService.findNearby(LAT, LNG, null, null).stream()
                .map(NearbyStoreDTO::adminId).toList());
        Long p1 = jdbc.queryForObject("SELECT id FROM products WHERE id_users = ? AND name = 'P1'", Long.class, storeA);
        assertFalse(productRepository.findActiveProductIds(Pageable.unpaged()).getContent().contains(p1));
        jdbc.update("UPDATE users SET store_enabled = TRUE WHERE id = ?", storeA);
        assertTrue(productRepository.findActiveProductIds(Pageable.unpaged()).getContent().contains(p1));
    }

    @Test
    void radioPorDefecto_traeLasCercanasOrdenadas_yCuentaElCatalogoActivo() {
        List<NearbyStoreDTO> result = storeLocatorService.findNearby(LAT, LNG, null, null);

        assertEquals(List.of(storeA, storeB), result.stream().map(NearbyStoreDTO::adminId).toList());
        NearbyStoreDTO a = result.getFirst();
        assertEquals(0, BigDecimal.ZERO.compareTo(a.distanceKm()));
        assertEquals(2L, a.activeProducts());                 // 1 nuevo activo + 1 SH (el inactivo no cuenta)
        assertEquals("Calle falsa 123", a.address());

        double distB = result.get(1).distanceKm().doubleValue();
        assertTrue(distB > 3.2 && distB < 3.5, "B deberia estar a ~3,3 km y esta a " + distB);
    }

    @Test
    void radioAmplio_incluyeLaLejana_yLimitCorta() {
        assertEquals(3, storeLocatorService.findNearby(LAT, LNG, 60.0, null).size());
        assertEquals(List.of(storeA), storeLocatorService.findNearby(LAT, LNG, 60.0, 1)
                .stream().map(NearbyStoreDTO::adminId).toList());
    }

    @Test
    void parametrosInvalidos_son400() {
        assertBadRequest(() -> storeLocatorService.findNearby(null, LNG, null, null));
        assertBadRequest(() -> storeLocatorService.findNearby(91.0, LNG, null, null));
        assertBadRequest(() -> storeLocatorService.findNearby(LAT, -181.0, null, null));
        assertBadRequest(() -> storeLocatorService.findNearby(LAT, LNG, 0.0, null));
        assertBadRequest(() -> storeLocatorService.findNearby(LAT, LNG, 101.0, null));
        assertBadRequest(() -> storeLocatorService.findNearby(LAT, LNG, null, 51));
    }

    @Test
    void adminFijaYQuitaSuUbicacion() {
        long nueva = jdbc.queryForObject(
                "INSERT INTO users (email, password, business_name) VALUES ('geo-d@test.local', 'x', 'Tienda D') RETURNING id",
                Long.class);
        assertTrue(storeLocatorService.findNearby(LAT, LNG, 20.0, null).stream().noneMatch(s -> s.adminId() == nueva));

        UserResponseDTO updated = userService.updateLocation(nueva,
                new UpdateStoreLocationRequestDTO(LAT - 0.01, LNG + 0.0123456789, "  Av. Siempre Viva  "));
        assertEquals(0, new BigDecimal("-129.987654").compareTo(updated.longitude())); // redondeo a 6 decimales
        assertEquals("Av. Siempre Viva", updated.address());
        assertTrue(storeLocatorService.findNearby(LAT, LNG, 20.0, null).stream().anyMatch(s -> s.adminId() == nueva));

        UserResponseDTO cleared = userService.clearLocation(nueva);
        assertNull(cleared.latitude());
        assertTrue(storeLocatorService.findNearby(LAT, LNG, 20.0, null).stream().noneMatch(s -> s.adminId() == nueva));

        assertBadRequest(() -> userService.updateLocation(nueva, new UpdateStoreLocationRequestDTO(LAT, null, null)));
    }

    @Test
    void seguridad_nearbyEsPublico_yLocationSoloAdmin() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();

        assertEquals(200, mvc.perform(get("/api/stores/nearby").param("lat", "-45").param("lng", "-130"))
                .andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/stores/nearby").param("lat", "-45"))
                .andReturn().getResponse().getStatus());

        String clientToken = jwtService.generateClientToken(900_002L, "client-test@example.com", "CLIENT");
        assertEquals(403, mvc.perform(put("/api/user/location")
                        .header("Authorization", "Bearer " + clientToken)
                        .contentType("application/json").content("{\"latitude\":1,\"longitude\":1}"))
                .andReturn().getResponse().getStatus());
        assertEquals(401, mvc.perform(put("/api/user/location")
                        .contentType("application/json").content("{\"latitude\":1,\"longitude\":1}"))
                .andReturn().getResponse().getStatus());
    }

    private static void assertBadRequest(Executable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call);
        assertEquals(400, ex.getStatusCode().value());
    }
}
