package com.apiproject.DTOs.General;

import java.math.BigDecimal;
import java.util.List;

/**
 * GET /api/stores/routes/compare: que tienda le queda mas cerca al cliente POR CALLES.
 * routesAvailable=false si OSRM no respondio: las tiendas vienen igual, ordenadas por linea recta,
 * con distanceKm/durationMin en null (el front puede mostrar "~X km en linea recta").
 */
public record StoreRouteComparisonDTO(
        String mode,
        boolean routesAvailable,
        List<Item> stores
) {
    /**
     * Una tienda comparada. rank 1 = la que tarda menos (o la mas cercana en linea recta si no hay rutas).
     * reachable=false: OSRM no encontro camino (va al final). extraMinVsFastest = minutos de mas
     * respecto a la mas rapida (0 en la primera; null si no hay ruta).
     */
    public record Item(
            int rank,
            Long adminId,
            String businessName,
            String photo,
            String address,
            BigDecimal latitude,
            BigDecimal longitude,
            Long activeProducts,
            BigDecimal straightLineKm,
            boolean reachable,
            BigDecimal distanceKm,
            BigDecimal durationMin,
            BigDecimal extraMinVsFastest
    ) {
    }
}
