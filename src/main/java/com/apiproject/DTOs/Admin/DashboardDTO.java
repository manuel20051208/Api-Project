package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.repositories.projection.ClientSummaryProjection;
import org.springframework.data.domain.Page;

import java.time.LocalDate;
import java.util.List;

public record DashboardDTO(
        BigDecimal totalSales,
        Long totalProducts,
        Long totalClients,
        List<MonthlyDataDTO> monthlyData,
        Page<ClientSummaryProjection> showLatestSales,
        // rango aplicado (inclusivo); sin parametros = 1 de enero del anio en curso .. hoy
        LocalDate from,
        LocalDate to
) {
    public DashboardDTO() {
        this(null, null);
    }

    public DashboardDTO(LocalDate from, LocalDate to) {
        this(BigDecimal.ZERO, 0L, 0L, List.of(new MonthlyDataDTO()), Page.empty(), from, to);
    }

    public record MonthlyDataDTO(
            String monthName,
            BigDecimal monthlyTotal,
            Long numberOfProducts,
            Long countClients,
            // un rango puede cruzar anios: monthName solo no basta para ubicar el mes
            Integer year
    ) {
        public MonthlyDataDTO(){
            this(null, BigDecimal.ZERO, 0L, 0L, null);
        }
    }
}
