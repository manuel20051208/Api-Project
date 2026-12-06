package com.apiproject.DTOs.Professional;

import java.util.List;

/**
 * Estadisticas globales del modulo de servicios (GET /api/professionals/stats, publico): para que el
 * cliente confie en la app. Solo profesionales activos; tasas 0..1 o null sin datos.
 */
public record PlatformTrustStatsDTO(
        long activeProfessionals,
        long availableNow,
        long completedJobs,
        long completedJobsLast30Days,
        long totalReviews,
        Double averageRating,
        /** resenas con 4 o 5 estrellas / total de resenas */
        Double satisfactionRate,
        Long medianResponseMinutes,
        /** clientes que contrataron al mismo profesional 2+ veces / clientes con alguna completada */
        Double repeatHireRate,
        List<CategoryStatsDTO> topCategories
) {
    /** Devolvemos las cifras de confianza agrupadas por categoria de servicio. */
    public record CategoryStatsDTO(String category, long professionals, long completedJobs, Double averageRating) {}
}
