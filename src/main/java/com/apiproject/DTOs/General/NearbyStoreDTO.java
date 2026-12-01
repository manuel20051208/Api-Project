package com.apiproject.DTOs.General;

import java.math.BigDecimal;

/**
 * Una tienda en GET /api/stores/nearby. distanceKm con 2 decimales (linea recta, Haversine).
 * activeProducts = catalogo activo (nuevos + segunda mano), para que el front pueda
 * ocultar o atenuar tiendas vacias.
 */
public record NearbyStoreDTO(
        Long adminId,
        String businessName,
        String photo,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal distanceKm,
        Long activeProducts
) {
}
