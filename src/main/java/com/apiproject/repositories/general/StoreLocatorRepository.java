package com.apiproject.repositories.general;

import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.repositories.projection.NearbyStoreProjection;
import com.apiproject.repositories.projection.StorePhoneProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;

/** Buscamos tiendas por ubicación y calculamos su distancia para el mapa. */
public interface StoreLocatorRepository extends Repository<UserAdmin, Long> {

    /** Telefonos de las tiendas seleccionadas en una sola consulta. */
    @Query(value = "SELECT u.id AS admin_id, u.phone FROM users u WHERE u.id IN (:ids)", nativeQuery = true)
    List<StorePhoneProjection> findPhonesByAdminIds(@Param("ids") Collection<Long> ids);

    /**
     * Tiendas con ubicacion a menos de radiusKm de (lat, lng), mas cercanas primero.
     * 1) La caja [minLat..maxLat] x [minLng..maxLng] (la calcula el service) descarta casi
     *    todo usando idx_users_location. 2) Haversine (radio terrestre 6371 km) da la distancia
     *    exacta y filtra el circulo. LEAST(1, ...) evita NaN de ASIN por redondeo.
     */
    @Query(value = """
            SELECT admin_id, business_name, photo, address, latitude, longitude, distance_km, active_products
            FROM (
                SELECT u.id                AS admin_id,
                       u.business_name,
                       u.profile_photo_url AS photo,
                       u.store_address     AS address,
                       u.latitude,
                       u.longitude,
                       6371.0 * 2 * ASIN(LEAST(1.0, SQRT(
                           POWER(SIN(RADIANS(u.latitude::float8 - :lat) / 2), 2)
                         + COS(RADIANS(:lat)) * COS(RADIANS(u.latitude::float8))
                         * POWER(SIN(RADIANS(u.longitude::float8 - :lng) / 2), 2)
                       ))) AS distance_km,
                       (SELECT COUNT(*) FROM products p WHERE p.id_users = u.id AND p.active)
                     + (SELECT COUNT(*) FROM secondhand_product sp WHERE sp.id_users = u.id AND sp.active) AS active_products
                FROM users u
                WHERE u.latitude IS NOT NULL AND u.store_enabled
                  AND u.latitude  BETWEEN :minLat AND :maxLat
                  AND u.longitude BETWEEN :minLng AND :maxLng
            ) t
            WHERE distance_km <= :radiusKm
            ORDER BY distance_km, admin_id
            LIMIT :limit
            """, nativeQuery = true)
    List<NearbyStoreProjection> findNearby(@Param("lat") double lat,
                                           @Param("lng") double lng,
                                           @Param("radiusKm") double radiusKm,
                                           @Param("minLat") double minLat,
                                           @Param("maxLat") double maxLat,
                                           @Param("minLng") double minLng,
                                           @Param("maxLng") double maxLng,
                                           @Param("limit") int limit);

    /**
     * Tiendas elegidas por id (las que tienen ubicacion; las demas no salen), con su distancia en
     * linea recta a (lat, lng). Para la ruta a una tienda y la comparacion por adminIds.
     */
    @Query(value = """
            SELECT u.id                AS admin_id,
                   u.business_name,
                   u.profile_photo_url AS photo,
                   u.store_address     AS address,
                   u.latitude,
                   u.longitude,
                   6371.0 * 2 * ASIN(LEAST(1.0, SQRT(
                       POWER(SIN(RADIANS(u.latitude::float8 - :lat) / 2), 2)
                     + COS(RADIANS(:lat)) * COS(RADIANS(u.latitude::float8))
                     * POWER(SIN(RADIANS(u.longitude::float8 - :lng) / 2), 2)
                   ))) AS distance_km,
                   (SELECT COUNT(*) FROM products p WHERE p.id_users = u.id AND p.active)
                 + (SELECT COUNT(*) FROM secondhand_product sp WHERE sp.id_users = u.id AND sp.active) AS active_products
            FROM users u
            WHERE u.id IN (:ids)
              AND u.latitude IS NOT NULL AND u.store_enabled
              AND u.longitude IS NOT NULL
            ORDER BY distance_km, u.id
            """, nativeQuery = true)
    List<NearbyStoreProjection> findStoresByIds(@Param("lat") double lat,
                                                @Param("lng") double lng,
                                                @Param("ids") Collection<Long> ids);
}
