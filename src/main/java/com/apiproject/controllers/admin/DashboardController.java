package com.apiproject.controllers.admin;

import com.apiproject.DTOs.Admin.DashboardDTO;
import com.apiproject.enums.FileTypes;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;

/**
 * Dashboard del admin: totales, ventas por mes y ultimas ventas, todo filtrado por el admin
 * del token. Tambien genera el mismo informe en Excel o PDF para descargar.
 * Solo ADMIN: la ruta /dashboard-controller no lleva /api.
 */
@Tag(name = "Admin Dashboard", description = "Dashboard analytics and metrics")
@RestController
@RequiredArgsConstructor
@RequestMapping("/dashboard-controller")
public class DashboardController {

    private final DashboardService dashboardService;

    @Operation(summary = "Metricas del dashboard",
            description = "from/to opcionales (yyyy-MM-dd, inclusivos). Sin parametros: 1 de enero del anio en curso hasta hoy. "
                    + "Cada mes trae year porque el rango puede cruzar anios. from > to = 400.")
    @GetMapping("/get-data-dashboard")
    public DashboardDTO getDashboardData(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return dashboardService.getDashboard(authenticatedUser.id(), from, to);
    }

    // El mismo informe del dashboard, pero armado como archivo Excel para que el admin lo descargue.
    @Operation(summary = "download the dashboard report in excel format")
    @GetMapping("/excel")
    public ResponseEntity<byte[]> downloadExcelReport(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        return dashboardService.downloadReport(authenticatedUser.id(), FileTypes.EXCEL, from, to);
    }

    // Igual que el Excel, pero en PDF (misma fabrica de reportes, otro formato).
    @Operation(summary = "download the dashboard report in pdf format")
    @GetMapping("/pdf")
    public ResponseEntity<byte[]> downloadPdfReport(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        return dashboardService.downloadReport(authenticatedUser.id(), FileTypes.PDF, from, to);
    }
}
