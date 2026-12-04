package com.apiproject.DTOs.Professional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Estadisticas de confianza de UN profesional (GET /api/professionals/{id}/trust). Todo sale de
 * contrataciones reales y resenas verificadas (solo de contrataciones COMPLETED).
 * <ul>
 *   <li>ratingAverage: null sin resenas. bayesianRating: promedio suavizado (ver TrustMath), sirve para ordenar.</li>
 *   <li>ratingDistribution: claves 1..5 (siempre las 5) con la cantidad de resenas.</li>
 *   <li>Tasas 0..1 (null si no hay base para calcularlas): acceptanceRate = aceptadas / respondidas;
 *       completionRate = completadas / aceptadas; cancellationRate = canceladas / total de contrataciones.</li>
 *   <li>medianResponseMinutes: mediana entre la solicitud y la respuesta (aceptar/rechazar); null sin datos.</li>
 *   <li>trustScore 0..100 y badges: VERIFIED_EMAIL, TOP_RATED, FAST_RESPONSE, RECURRING_CLIENTS, EXPERIENCED, NEW_PROFESSIONAL.</li>
 * </ul>
 */
public record ProfessionalTrustDTO(
        Long profileId,
        Double ratingAverage,
        long ratingCount,
        double bayesianRating,
        Map<Integer, Long> ratingDistribution,
        long completedJobs,
        long totalHires,
        long uniqueClients,
        long repeatClients,
        Double repeatClientRate,
        Double acceptanceRate,
        Double completionRate,
        Double cancellationRate,
        Long medianResponseMinutes,
        LocalDateTime memberSince,
        boolean emailVerified,
        int trustScore,
        List<String> badges
) {}
