package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Un profesional cercano que coincide con lo que se busca (GET /api/professionals/nearby).
 * relevance 0..1 (texto + semantica), rankScore = relevancia ajustada por distancia y confianza.
 * withinServiceArea: la ubicacion del cliente queda dentro de su radio de trabajo.
 * matchedBy: SEMANTIC | TEXT | BOTH.
 */
public record NearbyProfessionalDTO(
        Long profileId,
        String displayName,
        String headline,
        String category,
        String photo,
        String phone,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal distanceKm,
        BigDecimal serviceRadiusKm,
        boolean withinServiceArea,
        boolean available,
        BigDecimal hourlyRate,
        Double ratingAverage,
        long ratingCount,
        long completedJobs,
        double relevance,
        double rankScore,
        String matchedBy,
        List<ProfessionalOfferingDTO> services
) {}
