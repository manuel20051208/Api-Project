package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * GET /api/professionals/me/dashboard?from=&to= (ADMIN). Contrataciones creadas en el rango [from, to];
 * revenue = suma de agreedPrice de las COMPLETED (completadas en el rango). Las cifras de confianza
 * (rating, trustScore, tasas, mediana) son historicas, igual que en /trust.
 */
public record ProfessionalDashboardDTO(
        LocalDate from,
        LocalDate to,
        Map<String, Long> hiresByStatus,
        long totalHires,
        long completedJobs,
        BigDecimal revenue,
        BigDecimal averageTicket,
        Double ratingAverage,
        long ratingCount,
        int trustScore,
        Double acceptanceRate,
        Double completionRate,
        Long medianResponseMinutes,
        List<Day> series,
        List<TopService> topServices
) {
    /** Un dia del rango (todos los dias, con ceros). */
    public record Day(LocalDate date, long hires, long completed, BigDecimal revenue) {}

    /** Servicios mas contratados en el rango (max 5). */
    public record TopService(Long serviceId, String title, long hires, long completed, BigDecimal revenue) {}
}
