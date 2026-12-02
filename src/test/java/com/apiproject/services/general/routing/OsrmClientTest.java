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
    void trip_traduceWaypointIndexAOrdenDeVisita_yParametrosDeIdaYVuelta() {
        // Entradas: 0=origen, 1=TO, 2=X, 3=Y. OSRM visita origen → Y → TO → X (waypoint_index 0,2,3,1).
        server.expect(requestTo("http://osrm.test/trip/v1/driving/-74.788900,10.987800;-74.807000,11.004100;"
                        + "1.000000,1.000000;2.000000,2.000000"
                        + "?source=first&destination=any&roundtrip=true&overview=full&geometries=geojson&steps=false"))
                .andRespond(withSuccess("""
                        {"code":"Ok",
                         "trips":[{"distance":10000,"duration":1200,
                           "geometry":{"type":"LineString","coordinates":[[-74.7889,10.9878],[2,2]]},
                           "legs":[{"distance":1000,"duration":100},{"distance":2000,"duration":200},
                                   {"distance":3000,"duration":300},{"distance":4000,"duration":600}]}],
                         "waypoints":[{"waypoint_index":0,"trips_index":0},{"waypoint_index":2,"trips_index":0},
                                      {"waypoint_index":3,"trips_index":0},{"waypoint_index":1,"trips_index":0}]}
                        """, MediaType.APPLICATION_JSON));

        OsrmClient.Trip trip = client.trip(TravelMode.DRIVING, FROM,
                List.of(TO, new GeoPoint(1, 1), new GeoPoint(2, 2)), true, false).orElseThrow();

        assertEquals(List.of(2, 0, 1), trip.order()); // Y, TO, X como indices de destinations
        assertEquals(4, trip.legs().size());          // 3 tramos + el regreso
        assertEquals(1200, trip.durationSeconds());
        server.verify();
    }

    @Test
    void trip_finalFijoSinRegreso_usaDestinationLast_yVariosTripsEsSinCamino() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("source=first&destination=last&roundtrip=false")))
                .andRespond(withSuccess("""
                        {"code":"Ok","trips":[{"distance":1,"duration":1,"legs":[]},{"distance":1,"duration":1,"legs":[]}],
                         "waypoints":[{"waypoint_index":0,"trips_index":0},{"waypoint_index":0,"trips_index":1}]}
                        """, MediaType.APPLICATION_JSON));

        assertEquals(Optional.empty(), client.trip(TravelMode.WALKING, FROM, List.of(TO), false, true));
    }

    @Test
    void geoPoint_redondeaYCalculaLineaRecta() {
        assertEquals(new GeoPoint(10.9878, -74.7889), new GeoPoint(10.98784, -74.78886).rounded(4));
        double km = new GeoPoint(-45, -130).haversineKm(new GeoPoint(-44.97, -130));
        assertTrue(km > 3.3 && km < 3.4, "~3,34 km y dio " + km);
    }
}
