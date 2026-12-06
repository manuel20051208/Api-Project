package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.professional.ProfessionalProfile;
import com.apiproject.repositories.professional.ProfessionalProfileRepository;
import lombok.RequiredArgsConstructor;
import jakarta.persistence.EntityManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@RequiredArgsConstructor
// Armamos las senales de confianza desde contrataciones y resenas verificadas.
public class ProfessionalTrustService {
    private final JdbcTemplate jdbc;
    private final ProfessionalProfileRepository profiles;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    // Calculamos los indicadores de confianza de un perfil con contrataciones reales.
    public ProfessionalTrustDTO forProfile(Long id) {
        return forProfile(profiles.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado")));
    }

    /** Puntuacion: 40*(bayes/5) + 20*min(1,completadas/20) + 15*tasa de finalizacion
     * + 10*(1-tasa de cancelacion) + 10*rapidez de respuesta + 5 si verifico su correo.
     * Sin tasa de finalizacion o mediana se usa 0,5. Se redondea y limita a 0..100. */
    @Transactional(readOnly = true)
    public ProfessionalTrustDTO forProfile(ProfessionalProfile profile) {
        entityManager.flush();
        // Sacamos tasas, mediana y distribucion en una consulta para calcular la confianza con el mismo corte de datos.
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT c.email_verified AS verified,
                       (SELECT count(*) FROM service_hires h WHERE h.profile_id=p.id) AS total,
                       (SELECT count(*) FROM service_hires h WHERE h.profile_id=p.id AND h.status='COMPLETED') AS completed,
                       (SELECT count(DISTINCT h.client_id) FROM service_hires h WHERE h.profile_id=p.id AND h.status='COMPLETED') AS unique_clients,
                       (SELECT count(*) FROM (SELECT h.client_id FROM service_hires h WHERE h.profile_id=p.id AND h.status='COMPLETED' GROUP BY h.client_id HAVING count(*)>=2) x) AS repeat_clients,
                       (SELECT count(*) FROM service_hires h WHERE h.profile_id=p.id AND h.status='CANCELLED') AS cancelled,
                       (SELECT count(*) FROM service_hires h WHERE h.profile_id=p.id AND h.responded_at IS NOT NULL) AS responded,
                       (SELECT count(*) FROM service_hires h WHERE h.profile_id=p.id AND h.responded_at IS NOT NULL AND h.status IN ('ACCEPTED','COMPLETED','CANCELLED')) AS accepted,
                       (SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (h.responded_at-h.created_at))/60) FROM service_hires h WHERE h.profile_id=p.id AND h.responded_at IS NOT NULL) AS median_minutes,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id) AS ratings,
                       (SELECT avg(r.rating) FROM service_hire_reviews r WHERE r.profile_id=p.id) AS average_rating,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id AND r.rating=1) AS r1,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id AND r.rating=2) AS r2,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id AND r.rating=3) AS r3,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id AND r.rating=4) AS r4,
                       (SELECT count(*) FROM service_hire_reviews r WHERE r.profile_id=p.id AND r.rating=5) AS r5
                FROM professional_profiles p JOIN users c ON c.id=p.admin_id WHERE p.id=?
                """, profile.getId());
        long total = number(row, "total"), completed = number(row, "completed"), unique = number(row, "unique_clients");
        long repeat = number(row, "repeat_clients"), cancelled = number(row, "cancelled"), responded = number(row, "responded");
        long accepted = number(row, "accepted"), count = number(row, "ratings");
        Double average = decimal(row, "average_rating");
        Double averageRounded = average == null ? null : round(average);
        double bayesian = round(TrustMath.bayesianRating(average, count));
        Double repeatRate = rate(repeat, unique), acceptanceRate = rate(accepted, responded);
        Double completionRate = rate(completed, accepted), cancellationRate = rate(cancelled, total);
        Long median = row.get("median_minutes") == null ? null : Math.round(((Number) row.get("median_minutes")).doubleValue());
        boolean verified = Boolean.TRUE.equals(row.get("verified"));
        double responsiveness = median == null ? 0.5 : median <= 60 ? 1 : median <= 1440 ? 0.5 : 0;
        int score = (int) Math.round(40 * bayesian / 5 + 20 * Math.min(1.0, completed / 20.0)
                + 15 * (completionRate == null ? 0.5 : completionRate)
                + 10 * (1 - (cancellationRate == null ? 0 : cancellationRate)) + 10 * responsiveness + (verified ? 5 : 0));
        score = Math.max(0, Math.min(100, score));
        List<String> badges = new ArrayList<>();
        if (verified) badges.add("VERIFIED_EMAIL");
        if (count >= 5 && average != null && average >= 4.5) badges.add("TOP_RATED");
        if (median != null && median <= 60) badges.add("FAST_RESPONSE");
        if (repeat >= 2) badges.add("RECURRING_CLIENTS");
        if (completed >= 20 || profile.getYearsExperience() != null && profile.getYearsExperience() >= 5) badges.add("EXPERIENCED");
        if (completed == 0) badges.add("NEW_PROFESSIONAL");
        Map<Integer, Long> distribution = new LinkedHashMap<>();
        for (int i = 1; i <= 5; i++) distribution.put(i, number(row, "r" + i));
        return new ProfessionalTrustDTO(profile.getId(), averageRounded, count, bayesian, distribution, completed, total, unique, repeat,
                repeatRate, acceptanceRate, completionRate, cancellationRate, median, profile.getCreatedAt(), verified, score, badges);
    }

    /** La caché Caffeine global caduca a los diez minutos; las cifras pueden tener ese retraso. */
    @Cacheable(CacheConstants.PROFESSIONAL_PLATFORM_STATS)
    @Transactional(readOnly = true)
    public PlatformTrustStatsDTO platform() {
        entityManager.flush();
        // Contamos perfiles activos y calculamos tasas globales con subconsultas para no multiplicar filas por cada resena.
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT count(*) AS professionals, count(*) FILTER (WHERE p.available) AS available,
                       (SELECT count(*) FROM service_hires h JOIN professional_profiles x ON x.id=h.profile_id WHERE x.active AND h.status='COMPLETED') AS completed,
                       (SELECT count(*) FROM service_hires h JOIN professional_profiles x ON x.id=h.profile_id WHERE x.active AND h.status='COMPLETED' AND h.completed_at>=now()-interval '30 days') AS recent,
                       (SELECT count(*) FROM service_hire_reviews r JOIN professional_profiles x ON x.id=r.profile_id WHERE x.active) AS reviews,
                       (SELECT avg(r.rating) FROM service_hire_reviews r JOIN professional_profiles x ON x.id=r.profile_id WHERE x.active) AS average_rating,
                       (SELECT count(*) FROM service_hire_reviews r JOIN professional_profiles x ON x.id=r.profile_id WHERE x.active AND r.rating>=4) AS satisfied,
                       (SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (h.responded_at-h.created_at))/60) FROM service_hires h JOIN professional_profiles x ON x.id=h.profile_id WHERE x.active AND h.responded_at IS NOT NULL) AS median_minutes,
                       (SELECT count(DISTINCT z.client_id) FROM (SELECT h.profile_id,h.client_id FROM service_hires h JOIN professional_profiles x ON x.id=h.profile_id WHERE x.active AND h.status='COMPLETED' GROUP BY h.profile_id,h.client_id HAVING count(*)>=2) z) AS repeated_pairs,
                       (SELECT count(DISTINCT h.client_id) FROM service_hires h JOIN professional_profiles x ON x.id=h.profile_id WHERE x.active AND h.status='COMPLETED') AS client_pairs
                FROM professional_profiles p WHERE p.active
                """);
        // Agrupamos por categoria y contamos contrataciones distintas para que las resenas no dupliquen totales.
        List<PlatformTrustStatsDTO.CategoryStatsDTO> categories = jdbc.query("""
                SELECT p.category, count(DISTINCT p.id) AS professionals,
                       count(DISTINCT h.id) FILTER (WHERE h.status='COMPLETED') AS completed,
                       avg(r.rating) AS average_rating
                FROM professional_profiles p LEFT JOIN service_hires h ON h.profile_id=p.id
                LEFT JOIN service_hire_reviews r ON r.profile_id=p.id AND r.hire_id=h.id
                WHERE p.active GROUP BY p.category ORDER BY completed DESC, professionals DESC, p.category LIMIT 5
                """, (rs, n) -> new PlatformTrustStatsDTO.CategoryStatsDTO(rs.getString("category"), rs.getLong("professionals"), rs.getLong("completed"),
                rs.getObject("average_rating") == null ? null : round(rs.getDouble("average_rating"))));
        long reviews = number(row, "reviews");
        return new PlatformTrustStatsDTO(number(row, "professionals"), number(row, "available"), number(row, "completed"), number(row, "recent"),
                reviews, optionalRounded(row, "average_rating"), rate(number(row, "satisfied"), reviews),
                row.get("median_minutes") == null ? null : Math.round(((Number) row.get("median_minutes")).doubleValue()),
                rate(number(row, "repeated_pairs"), number(row, "client_pairs")), categories);
    }

    private static long number(Map<String, Object> row, String key) { return ((Number) row.get(key)).longValue(); }
    private static Double decimal(Map<String, Object> row, String key) { return row.get(key) == null ? null : ((Number) row.get(key)).doubleValue(); }
    private static Double optionalRounded(Map<String, Object> row, String key) { Double value = decimal(row, key); return value == null ? null : round(value); }
    private static double round(double value) { return Math.round(value * 100) / 100.0; }
    private static Double rate(long numerator, long denominator) { return denominator == 0 ? null : round((double) numerator / denominator); }
}
