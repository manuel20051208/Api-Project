package com.apiproject.services.general.routing;

import com.apiproject.config.CacheConstants;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Cliente HTTP de OSRM (rutas por calles). Un servidor (base URL) por {@link TravelMode}, porque
 * cada instancia de OSRM se compila con un solo perfil; el perfil del path ("driving") se ignora.
 * Por defecto usa los servidores publicos de FOSSGIS (routing.openstreetmap.de: car/foot/bike),
 * que piden uso moderado: por eso los resultados se cachean y la comparacion hace UNA llamada
 * a /table para todas las tiendas. Para trafico real, apuntar OSRM_*_URL a un OSRM propio.
 *
 * "Sin camino" (NoRoute / NoSegment: un punto que no cae cerca de ninguna calle) es un resultado
 * normal y si se cachea. Caidas, timeouts y respuestas raras salen como
 * {@link RoutingUnavailableException} y no se cachean.
 */
@Component
public class OsrmClient {

    /** Codigos de OSRM que significan "no hay camino", no "el servidor fallo". */
    private static final Set<String> NO_ROUTE_CODES = Set.of("NoRoute", "NoSegment", "NoTable", "NoTrips");

    private final Map<TravelMode, RestClient> clients = new EnumMap<>(TravelMode.class);

    @Autowired
    public OsrmClient(@Value("${app.routing.osrm.driving-url}") String drivingUrl,
                      @Value("${app.routing.osrm.walking-url}") String walkingUrl,
                      @Value("${app.routing.osrm.cycling-url}") String cyclingUrl,
                      @Value("${app.routing.osrm.connect-timeout-ms:3000}") long connectTimeoutMs,
                      @Value("${app.routing.osrm.read-timeout-ms:6000}") long readTimeoutMs,
                      @Value("${app.routing.osrm.user-agent:BizAdmin-API/1.0 (store routes)}") String userAgent) {
        // HttpURLConnection y no el cliente JDK: con este, Spring 7 pide gzip y al descomprimir la
        // respuesta de OSRM falla ("ZipException: incorrect header check"). Asi no se pide compresion.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        // RestClient.builder() propio: el proyecto no trae el auto-config de RestClient de Boot 4.
        RestClient.Builder base = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", userAgent)
                .defaultHeader("Accept-Encoding", "identity");
        clients.put(TravelMode.DRIVING, base.clone().baseUrl(stripSlash(drivingUrl)).build());
        clients.put(TravelMode.WALKING, base.clone().baseUrl(stripSlash(walkingUrl)).build());
        clients.put(TravelMode.CYCLING, base.clone().baseUrl(stripSlash(cyclingUrl)).build());
    }

    /** Para tests: un RestClient ya armado (p.ej. con MockRestServiceServer) para todos los modos. */
    OsrmClient(RestClient client) {
        for (TravelMode mode : TravelMode.values()) {
            clients.put(mode, client);
        }
    }

    /**
     * Ruta por calles origen → destino con la geometria completa (GeoJSON).
     * Optional.empty() si no hay camino.
     */
    @Cacheable(value = CacheConstants.STORE_ROUTES, key = "{#mode, #from, #to}")
    public Optional<Route> route(TravelMode mode, GeoPoint from, GeoPoint to) {
        RouteResponse body;
        try {
            body = clients.get(mode).get()
                    // Sin variables de plantilla: estas codificarian "," y ";" (%2C/%3B) y OSRM no los entiende.
                    .uri("/route/v1/driving/" + from.toOsrm() + ";" + to.toOsrm()
                            + "?overview=full&geometries=geojson&steps=false")
                    .retrieve()
                    .body(RouteResponse.class);
        } catch (RestClientException ex) {
            if (isNoRoute(ex)) {
                return Optional.empty();
            }
            throw unavailable(ex);
        }
        if (body != null && NO_ROUTE_CODES.contains(body.code())) {
            return Optional.empty();
        }
        if (body == null || !"Ok".equals(body.code())) {
            throw new RoutingUnavailableException("OSRM /route respondio " + (body == null ? "vacio" : body.code()));
        }
        if (body.routes() == null || body.routes().isEmpty()) {
            return Optional.empty();
        }
        RouteJson r = body.routes().getFirst();
        List<double[]> coordinates = r.geometry() == null || r.geometry().coordinates() == null
                ? List.of()
                : r.geometry().coordinates().stream().map(c -> new double[]{c.get(0), c.get(1)}).toList();
        return Optional.of(new Route(r.distance(), r.duration(), coordinates));
    }

    /**
     * Distancia y duracion del origen a cada destino en UNA llamada (/table, sources=0).
     * Lista alineada con {@code destinations}; null en la posicion de un destino sin camino.
     */
    @Cacheable(value = CacheConstants.STORE_ROUTE_TABLES, key = "{#mode, #from, #destinations}")
    public List<Leg> table(TravelMode mode, GeoPoint from, List<GeoPoint> destinations) {
        if (destinations.isEmpty()) {
            return List.of();
        }
        StringBuilder coords = new StringBuilder(from.toOsrm());
        destinations.forEach(d -> coords.append(';').append(d.toOsrm()));
        TableResponse body;
        try {
            body = clients.get(mode).get()
                    .uri("/table/v1/driving/" + coords + "?sources=0&annotations=duration,distance")
                    .retrieve()
                    .body(TableResponse.class);
        } catch (RestClientException ex) {
            if (isNoRoute(ex)) {
                return nulls(destinations.size());
            }
            throw unavailable(ex);
        }
        if (body != null && NO_ROUTE_CODES.contains(body.code())) {
            return nulls(destinations.size());
        }
        if (body == null || !"Ok".equals(body.code()) || body.durations() == null || body.durations().isEmpty()) {
            throw new RoutingUnavailableException("OSRM /table respondio " + (body == null ? "vacio" : body.code()));
        }
        List<Double> durations = body.durations().getFirst();
        List<Double> distances = body.distances() == null || body.distances().isEmpty()
                ? List.of() : body.distances().getFirst();
        List<Leg> legs = new ArrayList<>(destinations.size());
        for (int i = 0; i < destinations.size(); i++) {
            int col = i + 1; // la columna 0 es el propio origen
            Double duration = col < durations.size() ? durations.get(col) : null;
            Double distance = col < distances.size() ? distances.get(col) : null;
            legs.add(duration == null || distance == null ? null : new Leg(distance, duration));
        }
        return legs;
    }

    /**
     * Problema del viajante (TSP) con /trip: orden optimo para visitar todos los destinos saliendo de
     * {@code from}. roundTrip=true vuelve al origen; false termina en el ultimo visitado, o en el
     * ultimo de {@code destinations} si {@code fixedEnd} (ese destino queda fijo como final).
     * OSRM prueba todos los ordenes con pocos puntos y usa una heuristica con muchos.
     * Optional.empty() si algun punto no tiene camino.
     */
    @Cacheable(value = CacheConstants.STORE_TRIPS, key = "{#mode, #from, #destinations, #roundTrip, #fixedEnd}")
    public Optional<Trip> trip(TravelMode mode, GeoPoint from, List<GeoPoint> destinations,
                               boolean roundTrip, boolean fixedEnd) {
        StringBuilder coords = new StringBuilder(from.toOsrm());
        destinations.forEach(d -> coords.append(';').append(d.toOsrm()));
        String query = "?source=first&destination=" + (fixedEnd ? "last" : "any")
                + "&roundtrip=" + roundTrip + "&overview=full&geometries=geojson&steps=false";
        TripResponse body;
        try {
            body = clients.get(mode).get()
                    .uri("/trip/v1/driving/" + coords + query)
                    .retrieve()
                    .body(TripResponse.class);
        } catch (RestClientException ex) {
            if (isNoRoute(ex)) {
                return Optional.empty();
            }
            throw unavailable(ex);
        }
        if (body != null && NO_ROUTE_CODES.contains(body.code())) {
            return Optional.empty();
        }
        if (body == null || !"Ok".equals(body.code()) || body.trips() == null || body.trips().size() != 1
                || body.waypoints() == null || body.waypoints().size() != destinations.size() + 1) {
            // Mas de un trip = puntos en componentes desconectados del grafo (p.ej. una isla)
            if (body != null && body.trips() != null && body.trips().size() > 1) {
                return Optional.empty();
            }
            throw new RoutingUnavailableException("OSRM /trip respondio " + (body == null ? "vacio" : body.code()));
        }
        // waypoints[i] = coordenada de entrada i; waypoint_index = su posicion en el recorrido.
        Integer[] byPosition = new Integer[destinations.size() + 1];
        for (int i = 0; i < body.waypoints().size(); i++) {
            byPosition[body.waypoints().get(i).waypointIndex()] = i;
        }
        List<Integer> order = new ArrayList<>(destinations.size());
        for (int pos = 1; pos < byPosition.length; pos++) {
            order.add(byPosition[pos] - 1); // indice dentro de destinations (la entrada 0 es el origen)
        }
        TripJson t = body.trips().getFirst();
        List<Leg> legs = t.legs() == null ? List.of()
                : t.legs().stream().map(l -> new Leg(l.distance(), l.duration())).toList();
        List<double[]> coordinates = t.geometry() == null || t.geometry().coordinates() == null
                ? List.of()
                : t.geometry().coordinates().stream().map(c -> new double[]{c.get(0), c.get(1)}).toList();
        return Optional.of(new Trip(t.distance(), t.duration(), order, legs, coordinates));
    }

    /** OSRM responde 400 con {"code":"NoRoute"|"NoSegment"} cuando no hay camino. */
    private static boolean isNoRoute(RestClientException ex) {
        if (!(ex instanceof HttpClientErrorException http)) {
            return false;
        }
        String body = http.getResponseBodyAsString();
        return NO_ROUTE_CODES.stream().anyMatch(code -> body.contains("\"" + code + "\""));
    }

    private static RoutingUnavailableException unavailable(RestClientException ex) {
        return new RoutingUnavailableException("No se pudo consultar OSRM: " + ex.getMessage(), ex);
    }

    private static List<Leg> nulls(int size) {
        List<Leg> legs = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            legs.add(null);
        }
        return legs;
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** distance en metros, duration en segundos, coordinates en orden GeoJSON [lng, lat]. */
    public record Route(double distanceMeters, double durationSeconds, List<double[]> coordinates) {
    }

    /**
     * Recorrido de /trip. order = indices de destinations en el orden de visita. legs = tramos en
     * orden (origen→1ª, 1ª→2ª, ...; con roundTrip el ultimo es el regreso al origen).
     */
    public record Trip(double distanceMeters, double durationSeconds, List<Integer> order,
                       List<Leg> legs, List<double[]> coordinates) {
    }

    /** Un destino de /table: metros y segundos. */
    public record Leg(double distanceMeters, double durationSeconds) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RouteResponse(String code, String message, List<RouteJson> routes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RouteJson(double distance, double duration, GeometryJson geometry) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GeometryJson(String type, List<List<Double>> coordinates) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TripResponse(String code, String message, List<TripJson> trips, List<TripWaypointJson> waypoints) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TripJson(double distance, double duration, GeometryJson geometry, List<LegJson> legs) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LegJson(double distance, double duration) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TripWaypointJson(@com.fasterxml.jackson.annotation.JsonProperty("waypoint_index") int waypointIndex,
                            @com.fasterxml.jackson.annotation.JsonProperty("trips_index") int tripsIndex) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TableResponse(String code, String message, List<List<Double>> durations, List<List<Double>> distances) {
    }
}
