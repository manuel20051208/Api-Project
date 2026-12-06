package com.apiproject.DTOs.General;

import java.math.BigDecimal;
import java.util.List;

/**
 * GET /api/stores/routes/trip: orden optimo para pasar por varias tiendas (problema del viajante,
 * OSRM /trip). stops viene en orden de visita; cada parada trae el tramo desde el punto anterior
 * (legDistanceKm/legDurationMin) y el acumulado al llegar (arrivalMin). returnLeg = tramo de vuelta
 * al origen (solo con roundTrip=true, si no null). Totales incluyen el regreso.
 * geometry = GeoJSON LineString del recorrido completo, coordinates en orden [lng, lat].
 */
public record StoreTripDTO(
        String mode,
        boolean roundTrip,
        BigDecimal distanceKm,
        BigDecimal durationMin,
        List<Stop> stops,
        Leg returnLeg,
        StoreRouteDTO.Geometry geometry
) {
    /** Devolvemos una tienda en el orden en que conviene visitarla. */
    public record Stop(
            int order,
            Long adminId,
            String businessName,
            String photo,
            String address,
            BigDecimal latitude,
            BigDecimal longitude,
            BigDecimal legDistanceKm,
            BigDecimal legDurationMin,
            BigDecimal arrivalMin
    ) {
    }

    /** Devolvemos distancia y tiempo entre dos paradas del recorrido. */
    public record Leg(BigDecimal distanceKm, BigDecimal durationMin) {
    }
}
