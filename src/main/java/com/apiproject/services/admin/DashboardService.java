package com.apiproject.services.admin;

import java.math.BigDecimal;

import com.apiproject.DTOs.Admin.DashboardDTO;
import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.config.CacheConstants;
import com.apiproject.enums.FileTypes;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.DashboardRepository;
import com.apiproject.repositories.admin.ReportDashboardRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.projection.ClientSummaryProjection;
import com.apiproject.repositories.projection.DashboardProjection;
import com.apiproject.repositories.projection.ReportDashboardProjection;
import com.apiproject.repositories.reportGenerator.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

/**
 * Todo lo que pinta el dashboard del admin: totales, datos por mes, ultimos clientes, rankings
 * y la descarga de reportes en Excel/PDF.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {
    private final UserRepository userRepository;
    private final DashboardRepository dashboardRepository;
    private final ClientsSummaryViewService clientsSummaryViewService;
    private final ReportDashboardRepository reportDashboardRepository;
    private final RankingsService rankingsService;
    private final ReportServiceFactory reportServiceFactory;

    /**
     * Dashboard en un rango de fechas (inclusivo por dia). Sin from/to = 1 de enero del anio
     * en curso hasta hoy, que es lo que mostraba antes. from > to = 400.
     */
    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.DASHBOARD, key = "#userId + '-' + #from + '-' + #to")
    public DashboardDTO getDashboard(Long userId, LocalDate from, LocalDate to) {
        // Normalizamos el rango (sin fechas = desde el 1 de enero hasta hoy) y validamos que el admin exista
        MetricsDateRange range = MetricsDateRange.forDashboard(from, to);
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }

        // Una sola query trae una fila por mes; los totales generales vienen repetidos en cada fila
        // (window functions), por eso los sacamos de la primera
        List<DashboardProjection> rows = dashboardRepository.findByUserIdBetween(
                userId, range.fromInclusive(), range.toExclusive());
        Page<ClientSummaryProjection> showLatestSales = clientsSummaryViewService.showAllForDashBoard(userId);

        // Sin ventas en el rango devolvemos el dashboard vacio pero con las fechas, para que el front no falle
        if (rows.isEmpty()) return new DashboardDTO(range.from(), range.to());

        BigDecimal totalSales = rows.getFirst().getTotalSales();
        Long totalProducts = rows.getFirst().getTotalProducts();
        Long totalClients = rows.getFirst().getTotalClients();

        List<DashboardDTO.MonthlyDataDTO> list = rows.stream()
                .map(d -> new DashboardDTO.MonthlyDataDTO(
                        d.getMonthName(),
                        d.getMonthlyTotal(),
                        d.getNumberOfProducts(),
                        d.getCountClients(),
                        d.getSalesYear()
                ))
                .toList();
        return new DashboardDTO(totalSales, totalProducts, totalClients, list, showLatestSales,
                range.from(), range.to());
    }

    /** Filas de los reportes. Sin from/to = todo el historico; con alguno, solo ese rango. */
    @Transactional(readOnly = true)
    public List<ReportDashboardProjection> getReportData(Long userId, LocalDate from, LocalDate to) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found");
        }
        if (MetricsDateRange.isEmpty(from, to)) {
            return reportDashboardRepository.findAllDashboard(userId);
        }
        MetricsDateRange range = MetricsDateRange.openStart(from, to);
        return reportDashboardRepository.findAllDashboardBetween(userId, range.fromInclusive(), range.toExclusive());
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> downloadReport(Long userId, FileTypes type,
                                                 LocalDate from, LocalDate to) throws IOException {
        // La factory nos da el generador segun el tipo (EXCEL o PDF), asi aqui no hay ifs por formato
        ReportService reportService = reportServiceFactory.getService(type);
        List<ReportDashboardProjection> data = getReportData(userId, from, to);
        byte[] file = reportService.export(data);

        // Headers para que el navegador lo descargue como archivo con su nombre y tipo
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(reportService.getContentType()));
        headers.setContentDispositionFormData("attachment", reportService.getFileName());
        headers.setContentLength(file.length);

        return ResponseEntity.ok()
                .headers(headers)
                .body(file);
    }

    // Rankings del dashboard: siempre el historico completo (sin rango de fechas)
    @Transactional(readOnly = true)
    public List<TheThreeBestClients> getBestClients(Long userId) {
        return rankingsService.getBestClients(userId, null, null);
    }

    @Transactional(readOnly = true)
    public List<TheThreeBestProducts> getBestProducts(Long userId) {
        return rankingsService.getBestProducts(userId, null, null);
    }
}
