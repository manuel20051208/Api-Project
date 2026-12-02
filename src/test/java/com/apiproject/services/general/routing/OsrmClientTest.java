package com.apiproject.services.general.routing;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Parseo de las respuestas de OSRM sin red (MockRestServiceServer). */
class OsrmClientTest {

    private static final GeoPoint FROM = new GeoPoint(10.9878, -74.7889);
    private static final GeoPoint TO = new GeoPoint(11.0041, -74.8070);

    private MockRestServiceServer server;
    private OsrmClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://osrm.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OsrmClient(builder.build());
    }

    @Test
    void route_parseaDistanciaDuracionYGeometria_enOrdenLngLat() {
        server.expect(requestTo("http://osrm.test/route/v1/driving/-74.788900,10.987800;-74.807000,11.004100"
                        + "?overview=full&geometries=geojson&steps=false"))
                .andRespond(withSuccess("""
                        {"code":"Ok","routes":[{"distance":3456.7,"duration":512.3,"weight":1,
                          "geometry":{"type":"LineString","coordinates":[[-74.7889,10.9878],[-74.8,11.0],[-74.807,11.0041]]}}],
                         "waypoints":[]}
                        """, MediaType.APPLICATION_JSON));

        OsrmClient.Route route = client.route(TravelMode.DRIVING, FROM, TO).orElseThrow();

        assertEquals(3456.7, route.distanceMeters());
        assertEquals(512.3, route.durationSeconds());
        assertEquals(3, route.coordinates().size());
        assertArrayEquals(new double[]{-74.7889, 10.9878}, route.coordinates().getFirst());
        server.verify();
    }

    @Test
    void route_noRouteEsVacio_noError() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/route/")))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"NoRoute\",\"message\":\"Impossible route between points\"}"));

        assertEquals(Optional.empty(), client.route(TravelMode.WALKING, FROM, TO));
    }

    @Test
    void route_caidaDelServidor_esRoutingUnavailable() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/route/")))
                .andRespond(withServerError());

        assertThrows(RoutingUnavailableException.class, () -> client.route(TravelMode.DRIVING, FROM, TO));
    }

    @Test
    void table_alineaConLosDestinos_ySaltaLaColumnaDelOrigen_yNullSinCamino() {
        server.expect(requestTo("http://osrm.test/table/v1/driving/-74.788900,10.987800;-74.807000,11.004100;1.000000,1.000000"
                        + "?sources=0&annotations=duration,distance"))
                .andRespond(withSuccess("""
                        {"code":"Ok","durations":[[0,600.5,null]],"distances":[[0,4200.0,null]],"sources":[],"destinations":[]}
                        """, MediaType.APPLICATION_JSON));

        List<OsrmClient.Leg> legs = client.table(TravelMode.CYCLING, FROM, List.of(TO, new GeoPoint(1, 1)));

        assertEquals(2, legs.size());
        assertEquals(new OsrmClient.Leg(4200.0, 600.5), legs.get(0));
        assertNull(legs.get(1));
        server.verify();
    }

    @Test
    void table_codigoRaro_esRoutingUnavailable() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/table/")))
                .andRespond(withSuccess("{\"code\":\"TooBig\"}", MediaType.APPLICATION_JSON));

        assertThrows(RoutingUnavailableException.class, () -> client.table(TravelMode.DRIVING, FROM, List.of(TO)));
    }

    @Test
    void geoPoint_redondeaYCalculaLineaRecta() {
        assertEquals(new GeoPoint(10.9878, -74.7889), new GeoPoint(10.98784, -74.78886).rounded(4));
        double km = new GeoPoint(-45, -130).haversineKm(new GeoPoint(-44.97, -130));
        assertTrue(km > 3.3 && km < 3.4, "~3,34 km y dio " + km);
    }
}
