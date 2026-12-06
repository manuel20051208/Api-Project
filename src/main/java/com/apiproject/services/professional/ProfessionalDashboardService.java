package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.ProfessionalDashboardDTO;
import com.apiproject.DTOs.Professional.ProfessionalTrustDTO;
import com.apiproject.entities.professional.ProfessionalProfile;
import com.apiproject.enums.HireStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Dashboard de servicios del ADMIN: una query por bloque, el rango lo pone el front (default ultimos 30 dias). */
@Service
@RequiredArgsConstructor
public class ProfessionalDashboardService {
    private static final int MAX_DAYS = 366;

    private final ProfessionalProfileService profiles;
    private final ProfessionalTrustService trust;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    // Reunimos contrataciones, ingresos y confianza dentro del rango que pide el admin.
    public ProfessionalDashboardDTO dashboard(Long adminId, LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (start.isAfter(end)) throw new ResponseStatusException(BAD_REQUEST, "from no puede ser posterior a to");
        if (ChronoUnit.DAYS.between(start, end) >= MAX_DAYS)
            throw new ResponseStatusException(BAD_REQUEST, "El rango maximo es de " + MAX_DAYS + " dias");
        ProfessionalProfile profile = profiles.requireMine(adminId);
        Long profileId = profile.getId();
        Date startDate = Date.valueOf(start), endExclusive = Date.valueOf(end.plusDays(1));

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (HireStatus status : HireStatus.values()) byStatus.put(status.name(), 0L);
        jdbc.query("""
                SELECT status, count(*) FROM service_hires
                WHERE profile_id = ? AND created_at >= ? AND created_at < ? GROUP BY status
                """, rs -> { byStatus.put(rs.getString(1), rs.getLong(2)); }, profileId, startDate, endExclusive);
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();

        Map<String, Object> done = jdbc.queryForMap("""
                SELECT count(*) AS completed, COALESCE(sum(agreed_price), 0) AS revenue,
                       count(agreed_price) AS priced
                FROM service_hires
                WHERE profile_id = ? AND status = 'COMPLETED' AND completed_at >= ? AND completed_at < ?
                """, profileId, startDate, endExclusive);
        long completed = ((Number) done.get("completed")).longValue();
        BigDecimal revenue = money((BigDecimal) done.get("revenue"));
        long priced = ((Number) done.get("priced")).longValue();
        BigDecimal averageTicket = priced == 0 ? null : revenue.divide(BigDecimal.valueOf(priced), 2, RoundingMode.HALF_UP);

        Map<LocalDate, long[]> counts = new TreeMap<>();
        Map<LocalDate, BigDecimal> money = new HashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) { counts.put(d, new long[2]); money.put(d, BigDecimal.ZERO); }
        jdbc.query("""
                SELECT created_at::date, count(*) FROM service_hires
                WHERE profile_id = ? AND created_at >= ? AND created_at < ? GROUP BY 1
                """, rs -> { counts.get(rs.getDate(1).toLocalDate())[0] = rs.getLong(2); }, profileId, startDate, endExclusive);
        jdbc.query("""
                SELECT completed_at::date, count(*), COALESCE(sum(agreed_price), 0) FROM service_hires
                WHERE profile_id = ? AND status = 'COMPLETED' AND completed_at >= ? AND completed_at < ? GROUP BY 1
                """, rs -> {
                    LocalDate day = rs.getDate(1).toLocalDate();
                    counts.get(day)[1] = rs.getLong(2);
                    money.put(day, money(rs.getBigDecimal(3)));
                }, profileId, startDate, endExclusive);
        List<ProfessionalDashboardDTO.Day> series = counts.entrySet().stream()
                .map(e -> new ProfessionalDashboardDTO.Day(e.getKey(), e.getValue()[0], e.getValue()[1], money.get(e.getKey())))
                .toList();

        // Ordenamos los servicios por contrataciones completadas para mostrar los cinco principales del rango.
        List<ProfessionalDashboardDTO.TopService> top = jdbc.query("""
                SELECT s.id, s.name_of_service, count(*) AS hires,
                       count(*) FILTER (WHERE h.status = 'COMPLETED') AS completed,
                       COALESCE(sum(h.agreed_price) FILTER (WHERE h.status = 'COMPLETED'), 0) AS revenue
                FROM service_hires h JOIN services_offered s ON s.id = h.professional_service_id
                WHERE h.profile_id = ? AND h.created_at >= ? AND h.created_at < ?
                GROUP BY s.id, s.name_of_service ORDER BY hires DESC, revenue DESC, s.id LIMIT 5
                """, (rs, row) -> new ProfessionalDashboardDTO.TopService(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), money(rs.getBigDecimal(5))), profileId, startDate, endExclusive);

        ProfessionalTrustDTO t = trust.forProfile(profile);
        return new ProfessionalDashboardDTO(start, end, byStatus, total, completed, revenue, averageTicket,
                t.ratingAverage(), t.ratingCount(), t.trustScore(), t.acceptanceRate(), t.completionRate(),
                t.medianResponseMinutes(), series, top);
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
