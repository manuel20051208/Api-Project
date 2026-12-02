package com.apiproject.services.general;

import com.apiproject.DTOs.General.NearbyStoreDTO;
import com.apiproject.repositories.general.StoreLocatorRepository;
import com.apiproject.repositories.projection.NearbyStoreProjection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Vendedores cercanos: tiendas (admins) con ubicacion dentro de un radio.
 * Sin cache a proposito: cada cliente manda coordenadas distintas (las keys no se repetirian).
 */
@Service
@RequiredArgsConstructor
public class StoreLocatorService {

    public static final double DEFAULT_RADIUS_KM = 10;
    public static final double MAX_RADIUS_KM = 100;
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 50;

    /** km por grado de latitud (y de longitud en el ecuador). */
    private static final double KM_PER_DEGREE = 111.32;

    private final StoreLocatorRepository storeLocatorRepository;

    @Transactional(readOnly = true)
    public List<NearbyStoreDTO> findNearby(Double lat, Double lng, Double radiusKm, Integer limit) {
        int max = limit != null ? limit : DEFAULT_LIMIT;
        if (max < 1 || max > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_LIMIT);
        }
        return findNearbyProjections(lat, lng, radiusKm, max).stream()
                .map(StoreLocatorService::toDto)
                .toList();
    }

    /**
     * Valida coordenadas y radio (default 10, max 100) y trae las tiendas del circulo, mas cercanas
     * primero. El limit ya validado lo pone quien llama (/nearby y la comparacion de rutas tienen topes distintos).
     */
    @Transactional(readOnly = true)
    public List<NearbyStoreProjection> findNearbyProjections(Double lat, Double lng, Double radiusKm, int limit) {
        validateCoordinates(lat, lng);
        double radius = radiusKm != null ? radiusKm : DEFAULT_RADIUS_KM;
        if (radius <= 0 || radius > MAX_RADIUS_KM) {
            throw new ResponseStatusException(BAD_REQUEST, "radiusKm debe ser mayor que 0 y maximo " + (int) MAX_RADIUS_KM);
        }
        BoundingBox box = BoundingBox.around(lat, lng, radius);
        return storeLocatorRepository.findNearby(lat, lng, radius,
                box.minLat(), box.maxLat(), box.minLng(), box.maxLng(), limit);
    }

    /** Valida lat (-90..90) y lng (-180..180); tambien lo usa el PUT de la ubicacion del admin. */
    public static void validateCoordinates(Double lat, Double lng) {
        if (lat == null || lng == null) {
            throw new ResponseStatusException(BAD_REQUEST, "latitude y longitude son obligatorias");
        }
        if (!Double.isFinite(lat) || lat < -90 || lat > 90) {
            throw new ResponseStatusException(BAD_REQUEST, "latitude debe estar entre -90 y 90");
        }
        if (!Double.isFinite(lng) || lng < -180 || lng > 180) {
            throw new ResponseStatusException(BAD_REQUEST, "longitude debe estar entre -180 y 180");
        }
    }

    private static NearbyStoreDTO toDto(NearbyStoreProjection p) {
        return new NearbyStoreDTO(
                p.getAdminId(),
                p.getBusinessName(),
                p.getPhoto(),
                p.getAddress(),
                p.getLatitude(),
                p.getLongitude(),
                BigDecimal.valueOf(p.getDistanceKm()).setScale(2, RoundingMode.HALF_UP),
                p.getActiveProducts());
    }

    /**
     * Caja que contiene el circulo de busqueda. Cerca de los polos, o si la caja cruza el
     * antimeridiano (±180), se usa todo el rango de longitudes: mas filas al Haversine,
     * pero nunca se pierde una tienda.
     */
    record BoundingBox(double minLat, double maxLat, double minLng, double maxLng) {
        static BoundingBox around(double lat, double lng, double radiusKm) {
            double dLat = radiusKm / KM_PER_DEGREE;
            double minLat = Math.max(-90, lat - dLat);
            double maxLat = Math.min(90, lat + dLat);

            double cos = Math.cos(Math.toRadians(lat));
            if (cos < 0.01) {
                return new BoundingBox(minLat, maxLat, -180, 180);
            }
            double dLng = radiusKm / (KM_PER_DEGREE * cos);
            double minLng = lng - dLng;
            double maxLng = lng + dLng;
            if (minLng < -180 || maxLng > 180) {
                return new BoundingBox(minLat, maxLat, -180, 180);
            }
            return new BoundingBox(minLat, maxLat, minLng, maxLng);
        }
    }
}
