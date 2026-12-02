package com.apiproject.services.general;

import com.apiproject.DTOs.General.StoreRouteComparisonDTO;
import com.apiproject.DTOs.General.StoreRouteDTO;
import com.apiproject.DTOs.General.StoreTripDTO;
import com.apiproject.repositories.general.StoreLocatorRepository;
import com.apiproject.repositories.projection.NearbyStoreProjection;
import com.apiproject.services.general.routing.GeoPoint;
import com.apiproject.services.general.routing.OsrmClient;
import com.apiproject.services.general.routing.RoutingUnavailableException;
import com.apiproject.services.general.routing.TravelMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.Optional;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT;

/**
 * Rutas por calles (OSRM) del cliente a las tiendas: una con su geometria para dibujarla, o varias
 * comparadas por tiempo para ver cual le queda mas cerca. Las tiendas y su linea recta salen de
 * {@link StoreLocatorRepository} (mismo Haversine que /nearby); OSRM solo pone calles y minutos.
 * El origen se redondea a 4 decimales (~11 m) para que clientes casi en el mismo punto compartan
 * el cache de {@link OsrmClient}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreRouteService {

    public static final int DEFAULT_COMPARE_LIMIT = 10;
    /** Tope de tiendas por comparacion: una sola llamada a /table, pero amable con el OSRM publico. */
    public static final int MAX_COMPARE = 25;
    /** Tope de paradas de un recorrido: con pocas OSRM da el optimo exacto, y es amable con el servidor publico. */
    public static final int MAX_TRIP_STOPS = 12;
    private static final int ORIGIN_DECIMALS = 4;

    private final StoreLocatorRepository storeLocatorRepository;
    private final StoreLocatorService storeLocatorService;
    private final OsrmClient osrmClient;

    @Transactional(readOnly = true)
    public StoreRouteDTO routeToStore(Long adminId, Double lat, Double lng, String modeParam) {
        StoreLocatorService.validateCoordinates(lat, lng);
        TravelMode mode = TravelMode.parse(modeParam);
        NearbyStoreProjection store = storeLocatorRepository.findStoresByIds(lat, lng, List.of(adminId))
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "La tienda no existe o no tiene ubicacion"));

        GeoPoint origin = new GeoPoint(lat, lng).rounded(ORIGIN_DECIMALS);
        GeoPoint destination = new GeoPoint(store.getLatitude().doubleValue(), store.getLongitude().doubleValue());
        Optional<OsrmClient.Route> route;
        try {
            route = osrmClient.route(mode, origin, destination);
        } catch (RoutingUnavailableException ex) {
            log.warn("OSRM no disponible para la ruta a la tienda {}: {}", adminId, ex.getMessage());
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "El servicio de rutas no esta disponible, intenta de nuevo en un momento");
        }
        OsrmClient.Route r = route.orElseThrow(() -> new ResponseStatusException(UNPROCESSABLE_CONTENT,
                "No se encontro un camino por calles hasta la tienda"));

        return new StoreRouteDTO(
                store.getAdminId(),
                store.getBusinessName(),
                store.getAddress(),
                store.getLatitude(),
                store.getLongitude(),
                mode.apiName(),
                km(r.distanceMeters()),
                minutes(r.durationSeconds()),
                scale(store.getDistanceKm(), 2),
                StoreRouteDTO.Geometry.lineString(r.coordinates()));
    }

    /**
     * Con adminIds compara esas tiendas (1..25, sin importar la distancia); sin adminIds compara las
     * cercanas de /nearby (radiusKm y limit con los mismos topes, limit default 10 y max 25).
     */
    @Transactional(readOnly = true)
    public StoreRouteComparisonDTO compare(Double lat, Double lng, List<Long> adminIds,
                                           Double radiusKm, Integer limit, String modeParam) {
        StoreLocatorService.validateCoordinates(lat, lng);
        TravelMode mode = TravelMode.parse(modeParam);
        List<NearbyStoreProjection> stores = loadStores(lat, lng, adminIds, radiusKm, limit);
        if (stores.isEmpty()) {
            return new StoreRouteComparisonDTO(mode.apiName(), true, List.of());
        }

        GeoPoint origin = new GeoPoint(lat, lng).rounded(ORIGIN_DECIMALS);
        List<GeoPoint> destinations = stores.stream()
                .map(s -> new GeoPoint(s.getLatitude().doubleValue(), s.getLongitude().doubleValue()))
                .toList();
        List<OsrmClient.Leg> legs;
        boolean available = true;
        try {
            legs = osrmClient.table(mode, origin, destinations);
        } catch (RoutingUnavailableException ex) {
            // Sin rutas la comparacion sigue sirviendo: se devuelve por linea recta y se avisa.
            log.warn("OSRM no disponible para comparar {} tiendas: {}", stores.size(), ex.getMessage());
            legs = null;
            available = false;
        }

        List<Candidate> candidates = new ArrayList<>(stores.size());
        for (int i = 0; i < stores.size(); i++) {
            candidates.add(new Candidate(stores.get(i), legs == null ? null : legs.get(i)));
        }
        // Mas rapida primero; sin camino al final; empates y "sin rutas" por linea recta.
        candidates.sort(Comparator
                .comparing((Candidate c) -> c.leg() == null ? Double.MAX_VALUE : c.leg().durationSeconds())
                .thenComparing(c -> c.leg() == null ? Double.MAX_VALUE : c.leg().distanceMeters())
                .thenComparing(c -> c.store().getDistanceKm())
                .thenComparing(c -> c.store().getAdminId()));

        Double fastest = candidates.getFirst().leg() == null ? null : candidates.getFirst().leg().durationSeconds();
        List<StoreRouteComparisonDTO.Item> items = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            NearbyStoreProjection s = c.store();
            OsrmClient.Leg leg = c.leg();
            items.add(new StoreRouteComparisonDTO.Item(
                    i + 1,
                    s.getAdminId(),
                    s.getBusinessName(),
                    s.getPhoto(),
                    s.getAddress(),
                    s.getLatitude(),
                    s.getLongitude(),
                    s.getActiveProducts(),
                    scale(s.getDistanceKm(), 2),
                    leg != null,
                    leg == null ? null : km(leg.distanceMeters()),
                    leg == null ? null : minutes(leg.durationSeconds()),
                    leg == null || fastest == null ? null : minutes(leg.durationSeconds() - fastest)));
        }
        return new StoreRouteComparisonDTO(mode.apiName(), available, items);
    }

    /**
     * Ruta por varias tiendas en el orden que menos tarda (TSP con OSRM /trip), saliendo del cliente.
     * roundTrip (default true) vuelve al origen. Sin regreso, la ultima parada la elige OSRM, salvo
     * que venga endAdminId: esa tienda queda fija como final (si no estaba en adminIds se agrega).
     */
    @Transactional(readOnly = true)
    public StoreTripDTO trip(Double lat, Double lng, List<Long> adminIds, Boolean roundTripParam,
                             Long endAdminId, String modeParam) {
        StoreLocatorService.validateCoordinates(lat, lng);
        TravelMode mode = TravelMode.parse(modeParam);
        boolean roundTrip = roundTripParam == null ? endAdminId == null : roundTripParam;
        if (roundTrip && endAdminId != null) {
            throw new ResponseStatusException(BAD_REQUEST, "endAdminId es para ida sin regreso: quita roundTrip=true");
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>(adminIds == null ? List.of() : adminIds);
        if (endAdminId != null) {
            ids.remove(endAdminId);
            ids.add(endAdminId); // la final va ultima: OSRM la fija con destination=last
        }
        if (ids.isEmpty() || ids.contains(null) || ids.size() > MAX_TRIP_STOPS) {
            throw new ResponseStatusException(BAD_REQUEST, "adminIds debe tener entre 1 y " + MAX_TRIP_STOPS + " tiendas");
        }

        Map<Long, NearbyStoreProjection> found = storeLocatorRepository.findStoresByIds(lat, lng, ids).stream()
                .collect(Collectors.toMap(NearbyStoreProjection::getAdminId, Function.identity()));
        List<Long> missing = ids.stream().filter(id -> !found.containsKey(id)).toList();
        if (!missing.isEmpty()) {
            // En un recorrido no se omite en silencio: el cliente cree que pasa por todas.
            throw new ResponseStatusException(NOT_FOUND, "Tiendas inexistentes o sin ubicacion: " + missing);
        }
        List<NearbyStoreProjection> stores = ids.stream().map(found::get).toList();
        List<GeoPoint> destinations = stores.stream()
                .map(s -> new GeoPoint(s.getLatitude().doubleValue(), s.getLongitude().doubleValue()))
                .toList();

        GeoPoint origin = new GeoPoint(lat, lng).rounded(ORIGIN_DECIMALS);
        Optional<OsrmClient.Trip> result;
        try {
            result = osrmClient.trip(mode, origin, destinations, roundTrip, endAdminId != null);
        } catch (RoutingUnavailableException ex) {
            log.warn("OSRM no disponible para el recorrido por {} tiendas: {}", stores.size(), ex.getMessage());
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "El servicio de rutas no esta disponible, intenta de nuevo en un momento");
        }
        OsrmClient.Trip t = result.orElseThrow(() -> new ResponseStatusException(UNPROCESSABLE_CONTENT,
                "No se encontro un camino por calles que pase por todas las tiendas"));

        List<StoreTripDTO.Stop> stops = new ArrayList<>(stores.size());
        double elapsed = 0;
        for (int pos = 0; pos < t.order().size(); pos++) {
            NearbyStoreProjection s = stores.get(t.order().get(pos));
            OsrmClient.Leg leg = pos < t.legs().size() ? t.legs().get(pos) : null;
            elapsed += leg == null ? 0 : leg.durationSeconds();
            stops.add(new StoreTripDTO.Stop(
                    pos + 1,
                    s.getAdminId(),
                    s.getBusinessName(),
                    s.getPhoto(),
                    s.getAddress(),
                    s.getLatitude(),
                    s.getLongitude(),
                    leg == null ? null : km(leg.distanceMeters()),
                    leg == null ? null : minutes(leg.durationSeconds()),
                    minutes(elapsed)));
        }
        StoreTripDTO.Leg returnLeg = null;
        if (roundTrip && t.legs().size() > t.order().size()) {
            OsrmClient.Leg back = t.legs().get(t.order().size());
            returnLeg = new StoreTripDTO.Leg(km(back.distanceMeters()), minutes(back.durationSeconds()));
        }
        return new StoreTripDTO(mode.apiName(), roundTrip, km(t.distanceMeters()), minutes(t.durationSeconds()),
                stops, returnLeg, StoreRouteDTO.Geometry.lineString(t.coordinates()));
    }

    private List<NearbyStoreProjection> loadStores(Double lat, Double lng, List<Long> adminIds,
                                                   Double radiusKm, Integer limit) {
        if (adminIds != null && !adminIds.isEmpty()) {
            if (radiusKm != null || limit != null) {
                throw new ResponseStatusException(BAD_REQUEST, "Usa adminIds o radiusKm/limit, no ambos");
            }
            LinkedHashSet<Long> ids = new LinkedHashSet<>(adminIds);
            if (ids.contains(null) || ids.size() > MAX_COMPARE) {
                throw new ResponseStatusException(BAD_REQUEST, "adminIds debe tener entre 1 y " + MAX_COMPARE + " ids validos");
            }
            return storeLocatorRepository.findStoresByIds(lat, lng, ids);
        }
        int max = limit != null ? limit : DEFAULT_COMPARE_LIMIT;
        if (max < 1 || max > MAX_COMPARE) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_COMPARE);
        }
        return storeLocatorService.findNearbyProjections(lat, lng, radiusKm, max);
    }

    private record Candidate(NearbyStoreProjection store, OsrmClient.Leg leg) {
    }

    private static BigDecimal km(double meters) {
        return scale(meters / 1000.0, 2);
    }

    private static BigDecimal minutes(double seconds) {
        return scale(seconds / 60.0, 1);
    }

    private static BigDecimal scale(Double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP);
    }
}
