package com.apiproject.services.admin;

import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Rango de fechas de las metricas (dashboard, rankings, reportes). Ambos extremos inclusivos
 * por dia: {@code from=2026-01-01&to=2026-01-31} trae todo enero. Las queries usan
 * {@link #fromInclusive()} y {@link #toExclusive()} ({@code created_at >= from AND created_at < to+1}),
 * asi no se pierden ventas del ultimo dia por la hora.
 */
public record MetricsDateRange(LocalDate from, LocalDate to) {

    /** Limite inferior cuando solo llega {@code to}: "todo lo anterior a". */
    static final LocalDate EARLIEST = LocalDate.of(2000, 1, 1);

    /**
     * Completa los extremos que falten ({@code from} → {@code defaultFrom}, {@code to} → hoy)
     * y valida {@code from <= to} (si no, 400).
     */
    public static MetricsDateRange resolve(LocalDate from, LocalDate to, LocalDate defaultFrom) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : defaultFrom;
        if (start.isAfter(end)) {
            throw new ResponseStatusException(BAD_REQUEST, "from no puede ser posterior a to");
        }
        return new MetricsDateRange(start, end);
    }

    /** Por defecto del dashboard: 1 de enero del anio en curso hasta hoy (lo que mostraba antes). */
    public static MetricsDateRange forDashboard(LocalDate from, LocalDate to) {
        return resolve(from, to, LocalDate.now().withDayOfYear(1));
    }

    /** Sin {@code from}: desde el inicio del historial. */
    public static MetricsDateRange openStart(LocalDate from, LocalDate to) {
        return resolve(from, to, EARLIEST);
    }

    public static boolean isEmpty(LocalDate from, LocalDate to) {
        return from == null && to == null;
    }

    public LocalDateTime fromInclusive() {
        return from.atStartOfDay();
    }

    public LocalDateTime toExclusive() {
        return to.plusDays(1).atStartOfDay();
    }
}
