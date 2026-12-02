package com.apiproject.services;

import com.apiproject.DTOs.General.StoreRouteComparisonDTO;
import com.apiproject.DTOs.General.StoreRouteDTO;
import com.apiproject.services.general.StoreRouteService;
import com.apiproject.services.general.routing.GeoPoint;
import com.apiproject.services.general.routing.OsrmClient;
import com.apiproject.services.general.routing.RoutingUnavailableException;
import com.apiproject.services.general.routing.TravelMode;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rutas a tiendas con OSRM simulado (@MockitoBean): lo que se prueba es la seleccion de tiendas,
 * el orden por tiempo, la degradacion sin OSRM y los codigos HTTP. Postgres real; @Transactional revierte.
 * Mismo punto del Pacifico sur que StoreLocatorTest: A en el centro, B a ~3,3 km, C a ~55 km.
 */
@SpringBootTest
@Transactional
class StoreRouteTest {

    private static final double LAT = -45.0;
    private static final double LNG = -130.0;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private StoreRouteService storeRouteService;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @MockitoBean private OsrmClient osrmClient;

    private long storeA;
    private long storeB;
    private long storeC;
    private long sinUbicacion;

    @BeforeEach
    void seed() {
        storeA = store("route-a@test.local", "Tienda A", LAT, LNG);
        storeB = store("route-b@test.local", "Tienda B", LAT + 0.03, LNG);
        storeC = store("route-c@test.local", "Tienda C", LAT + 0.5, LNG);
        sinUbicacion = jdbc.queryForObject(
                "INSERT INTO users (email, password, business_name) VALUES ('route-d@test.local', 'x', 'Tienda D') RETURNING id",
                Long.class);
    }

    private long store(String email, String name, double lat, double lng) {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password, business_name, latitude, longitude, store_address)
                VALUES (?, 'x', ?, ?, ?, 'Calle falsa 123') RETURNING id
                """, Long.class, email, name, lat, lng);
    }

    @Test
    void ruta_aUnaTienda_traeCallesLineaRectaYGeometria() {
        when(osrmClient.route(eq(TravelMode.WALKING), eq(new GeoPoint(LAT, LNG)), any())).thenReturn(Optional.of(
                new OsrmClient.Route(4321.0, 3000.0, List.of(new double[]{LNG, LAT}, new double[]{LNG, LAT + 0.03}))));

        StoreRouteDTO r = storeRouteService.routeToStore(storeB, LAT, LNG, "walking");

        assertEquals(storeB, r.adminId());
        assertEquals("walking", r.mode());
        assertEquals(0, new BigDecimal("4.32").compareTo(r.distanceKm()));
        assertEquals(0, new BigDecimal("50.0").compareTo(r.durationMin()));
        double recta = r.straightLineKm().doubleValue();
        assertTrue(recta > 3.2 && recta < 3.5, "linea recta ~3,3 km y dio " + recta);
        assertEquals("LineString", r.geometry().type());
        assertEquals(2, r.geometry().coordinates().size());
    }

    @Test
    void ruta_errores_404_422_503_y_400() {
        assertStatus(404, () -> storeRouteService.routeToStore(sinUbicacion, LAT, LNG, null));
        assertStatus(404, () -> storeRouteService.routeToStore(999_999_999L, LAT, LNG, null));
        assertStatus(400, () -> storeRouteService.routeToStore(storeA, LAT, LNG, "avion"));
        assertStatus(400, () -> storeRouteService.routeToStore(storeA, null, LNG, null));

        when(osrmClient.route(eq(TravelMode.DRIVING), any(), any())).thenReturn(Optional.empty());
        assertStatus(422, () -> storeRouteService.routeToStore(storeA, LAT, LNG, null));

        when(osrmClient.route(eq(TravelMode.DRIVING), any(), any())).thenThrow(new RoutingUnavailableException("caido"));
        assertStatus(503, () -> storeRouteService.routeToStore(storeA, LAT, LNG, "DRIVING"));
    }

    @Test
    void comparar_cercanas_ordenaPorTiempo_noPorLineaRecta_ySinCaminoAlFinal() {
        // Destinos en orden de linea recta: A, B, C. Por calles B es la mas rapida y C no tiene camino.
        when(osrmClient.table(eq(TravelMode.DRIVING), eq(new GeoPoint(LAT, LNG)), anyList())).thenReturn(Arrays.asList(
                new OsrmClient.Leg(9000, 900),   // A: rodeo largo (15 min)
                new OsrmClient.Leg(4000, 300),   // B: 5 min
                null));                           // C: sin camino

        StoreRouteComparisonDTO result = storeRouteService.compare(LAT, LNG, null, 60.0, null, null);

        assertTrue(result.routesAvailable());
        assertEquals(List.of(storeB, storeA, storeC), result.stores().stream().map(StoreRouteComparisonDTO.Item::adminId).toList());
        StoreRouteComparisonDTO.Item b = result.stores().get(0);
        StoreRouteComparisonDTO.Item a = result.stores().get(1);
        StoreRouteComparisonDTO.Item c = result.stores().get(2);
        assertEquals(1, b.rank());
        assertEquals(0, BigDecimal.ZERO.compareTo(b.extraMinVsFastest()));
        assertEquals(0, new BigDecimal("10.0").compareTo(a.extraMinVsFastest()));
        assertEquals(0, new BigDecimal("9.00").compareTo(a.distanceKm()));
        assertFalse(c.reachable());
        assertNull(c.durationMin());
        assertEquals(3, c.rank());
    }

    @Test
    void comparar_porAdminIds_ignoraLasSinUbicacion_ySinOsrmDevuelveLineaRecta() {
        when(osrmClient.table(any(), any(), anyList())).thenThrow(new RoutingUnavailableException("caido"));

        StoreRouteComparisonDTO result = storeRouteService.compare(LAT, LNG,
                List.of(storeC, storeA, sinUbicacion), null, null, "cycling");

        assertFalse(result.routesAvailable());
        assertEquals("cycling", result.mode());
        assertEquals(List.of(storeA, storeC), result.stores().stream().map(StoreRouteComparisonDTO.Item::adminId).toList());
        assertNull(result.stores().getFirst().durationMin());
        assertNull(result.stores().getFirst().extraMinVsFastest());
        assertNotNull(result.stores().getFirst().straightLineKm());
    }

    @Test
    void comparar_parametrosInvalidos_son400_yVacioSinLlamarOsrm() {
        assertStatus(400, () -> storeRouteService.compare(LAT, LNG, List.of(storeA), null, 5, null));
        assertStatus(400, () -> storeRouteService.compare(LAT, LNG, null, null, 26, null));
        assertStatus(400, () -> storeRouteService.compare(LAT, LNG, null, 101.0, null, null));
        assertStatus(400, () -> storeRouteService.compare(LAT, 200.0, null, null, null, null));
        List<Long> muchos = java.util.stream.LongStream.rangeClosed(1, 26).boxed().toList();
        assertStatus(400, () -> storeRouteService.compare(LAT, LNG, muchos, null, null, null));

        // Lejos de todo (Antartida): nadie en el radio → lista vacia, routesAvailable=true
        StoreRouteComparisonDTO vacio = storeRouteService.compare(-80.0, 10.0, null, null, null, null);
        assertTrue(vacio.stores().isEmpty());
    }

    @Test
    void seguridad_rutasSonPublicas() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
        when(osrmClient.route(any(), any(), any())).thenReturn(Optional.of(new OsrmClient.Route(1000, 60, List.of())));
        when(osrmClient.table(any(), any(), anyList())).thenReturn(Arrays.asList(new OsrmClient.Leg(1000, 60)));

        assertEquals(200, mvc.perform(get("/api/stores/" + storeA + "/route").param("lat", "-45").param("lng", "-130"))
                .andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/stores/routes/compare").param("lat", "-45").param("lng", "-130")
                        .param("adminIds", String.valueOf(storeA)))
                .andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/stores/routes/compare").param("lat", "-45"))
                .andReturn().getResponse().getStatus());
        assertEquals(404, mvc.perform(get("/api/stores/" + sinUbicacion + "/route").param("lat", "-45").param("lng", "-130"))
                .andReturn().getResponse().getStatus());
    }

    private static void assertStatus(int status, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, ex.getStatusCode().value());
    }
}
