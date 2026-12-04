package com.apiproject.repositories.search;

import com.apiproject.DTOs.Professional.ProfessionalOfferingDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Consultas de ubicacion, texto y tarjetas del buscador de profesionales. */
@Repository
@RequiredArgsConstructor
public class ProfessionalSearchRepository {
    private final JdbcTemplate jdbc;

    public record Candidate(Long id, String displayName, String headline, String category, String photo,
                            String phone, String address, BigDecimal latitude, BigDecimal longitude,
                            double distanceKm, BigDecimal serviceRadiusKm, boolean available, BigDecimal hourlyRate) {}
    public record Trust(Double ratingAverage, long ratingCount, long completedJobs) {}
    public record IndexSource(Long id, boolean active, String displayName, String headline,
                              String category, String skills, String bio, String offerings) {}

    /** La caja usa el indice de V27; Haversine recorta el circulo real. */
    public List<Candidate> nearby(double lat, double lng, double radius, double minLat, double maxLat,
                                  double minLng, double maxLng, String category, boolean availableOnly) {
        return jdbc.query("""
                SELECT * FROM (
                    SELECT p.id, p.display_name, p.headline, p.category, p.photo, p.phone, p.address,
                           p.latitude, p.longitude, p.service_radius_km, p.available, p.hourly_rate,
                           6371.0 * 2 * ASIN(LEAST(1.0, SQRT(
                             POWER(SIN(RADIANS(p.latitude::float8 - ?) / 2), 2)
                             + COS(RADIANS(?)) * COS(RADIANS(p.latitude::float8))
                             * POWER(SIN(RADIANS(p.longitude::float8 - ?) / 2), 2)
                           ))) AS distance_km
                    FROM professional_profiles p
                    WHERE p.active AND p.latitude BETWEEN ? AND ? AND p.longitude BETWEEN ? AND ?
                      AND (CAST(? AS text) IS NULL OR LOWER(p.category) = ?)
                      AND (NOT ? OR p.available)
                ) found WHERE distance_km <= ? ORDER BY distance_km, id
                """, (rs, row) -> new Candidate(rs.getLong("id"), rs.getString("display_name"),
                        rs.getString("headline"), rs.getString("category"), rs.getString("photo"),
                        rs.getString("phone"), rs.getString("address"), rs.getBigDecimal("latitude"),
                        rs.getBigDecimal("longitude"), rs.getDouble("distance_km"),
                        rs.getBigDecimal("service_radius_km"), rs.getBoolean("available"),
                        rs.getBigDecimal("hourly_rate")), lat, lat, lng, minLat, maxLat, minLng, maxLng,
                category == null ? null : category.toLowerCase(), category == null ? null : category.toLowerCase(),
                availableOnly, radius);
    }

    /** Coincidencia sobre el perfil o cualquier oferta activa, sin N+1. */
    public List<Long> textSearch(String query, Collection<Long> profileIds, int limit) {
        if (profileIds.isEmpty()) return List.of();
        String q = query.toLowerCase();
        String like = "%" + ProductSearchRepository.escapeLike(q) + "%";
        String[] tokens = java.util.Arrays.stream(q.split("[^\\p{L}]+"))
                .filter(token -> token.length() >= 3).toArray(String[]::new);
        return jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    SELECT p.id FROM professional_profiles p
                    LEFT JOIN LATERAL (
                        SELECT string_agg(s.title || ' ' || COALESCE(s.description, ''), ' ') AS text
                        FROM professional_services s WHERE s.profile_id = p.id AND s.active
                    ) offerings ON TRUE
                    WHERE p.active AND p.id = ANY(?)
                      AND (LOWER(p.display_name) LIKE ? ESCAPE '\\'
                        OR LOWER(p.headline) LIKE ? ESCAPE '\\'
                        OR LOWER(p.category) LIKE ? ESCAPE '\\'
                        OR LOWER(COALESCE(p.skills, '')) LIKE ? ESCAPE '\\'
                        OR LOWER(COALESCE(p.bio, '')) LIKE ? ESCAPE '\\'
                        OR LOWER(COALESCE(offerings.text, '')) LIKE ? ESCAPE '\\'
                        OR ? <% LOWER(p.display_name) OR ? <% LOWER(p.headline)
                        OR ? <% LOWER(COALESCE(p.skills, ''))
                        OR ? <% LOWER(COALESCE(offerings.text, ''))
                        OR EXISTS (SELECT 1 FROM unnest(?::text[]) token
                                   WHERE length(token) >= 3 AND
                                     LOWER(CONCAT_WS(' ', p.headline, p.category, p.skills, p.bio, offerings.text))
                                     LIKE '%' || token || '%'))
                    ORDER BY GREATEST(
                        word_similarity(?, LOWER(p.display_name)),
                        word_similarity(?, LOWER(p.headline)),
                        word_similarity(?, LOWER(COALESCE(p.skills, ''))),
                        word_similarity(?, LOWER(COALESCE(offerings.text, ''))),
                        CASE WHEN LOWER(p.category) LIKE ? ESCAPE '\\' THEN 0.6 ELSE 0 END
                    ) DESC, p.id LIMIT ?
                    """);
            ps.setArray(1, ids(con, profileIds));
            int n = 2;
            for (int j = 0; j < 6; j++) ps.setString(n++, like);
            for (int j = 0; j < 4; j++) ps.setString(n++, q);
            ps.setArray(n++, con.createArrayOf("text", tokens));
            for (int j = 0; j < 4; j++) ps.setString(n++, q);
            ps.setString(n++, like);
            ps.setInt(n, limit);
            return ps;
        }, (rs, row) -> rs.getLong(1));
    }

    /** Una agregacion para todas las calificaciones y los trabajos completos de los candidatos. */
    public Map<Long, Trust> trust(Collection<Long> profileIds) {
        Map<Long, Trust> result = new HashMap<>();
        if (profileIds.isEmpty()) return result;
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    SELECT p.id, r.average, COALESCE(r.total, 0), COALESCE(h.completed, 0)
                    FROM professional_profiles p
                    LEFT JOIN (SELECT profile_id, AVG(rating)::float8 AS average, COUNT(*) AS total
                               FROM service_hire_reviews WHERE profile_id = ANY(?) GROUP BY profile_id) r ON r.profile_id = p.id
                    LEFT JOIN (SELECT profile_id, COUNT(*) AS completed FROM service_hires
                               WHERE profile_id = ANY(?) AND status = 'COMPLETED' GROUP BY profile_id) h ON h.profile_id = p.id
                    WHERE p.id = ANY(?)
                    """);
            Array array = ids(con, profileIds);
            ps.setArray(1, array); ps.setArray(2, array); ps.setArray(3, array);
            return ps;
        }, (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getLong(1),
                new Trust(rs.getObject(2, Double.class), rs.getLong(3), rs.getLong(4))));
        return result;
    }

    public Map<Long, List<ProfessionalOfferingDTO>> offerings(Collection<Long> profileIds) {
        Map<Long, List<ProfessionalOfferingDTO>> result = new HashMap<>();
        if (profileIds.isEmpty()) return result;
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    SELECT profile_id, id, title, description, price_from, price_unit
                    FROM professional_services WHERE active AND profile_id = ANY(?) ORDER BY profile_id, id
                    """);
            ps.setArray(1, ids(con, profileIds));
            return ps;
        }, rs -> {
            List<ProfessionalOfferingDTO> list = result.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>());
            if (list.size() < 3) list.add(new ProfessionalOfferingDTO(rs.getLong(2), rs.getString(3),
                    rs.getString(4), rs.getBigDecimal(5), rs.getString(6)));
        });
        return result;
    }

    /** Texto estable de perfil + ofertas activas para calcular content_hash. */
    public IndexSource indexSource(Long profileId) {
        List<IndexSource> rows = jdbc.query("""
                SELECT p.id, p.active, p.display_name, p.headline, p.category, p.skills, p.bio,
                       (SELECT string_agg(s.title || ' ' || COALESCE(s.description, ''), ' ' ORDER BY s.id)
                        FROM professional_services s WHERE s.profile_id = p.id AND s.active)
                FROM professional_profiles p WHERE p.id = ?
                """, (rs, row) -> mapSource(rs), profileId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<IndexSource> activePage(long afterId, int size) {
        return jdbc.query("""
                SELECT p.id, p.active, p.display_name, p.headline, p.category, p.skills, p.bio,
                       (SELECT string_agg(s.title || ' ' || COALESCE(s.description, ''), ' ' ORDER BY s.id)
                        FROM professional_services s WHERE s.profile_id = p.id AND s.active)
                FROM professional_profiles p WHERE p.active AND p.id > ? ORDER BY p.id LIMIT ?
                """, (rs, row) -> mapSource(rs), afterId, size);
    }

    public int deleteOrphanEmbeddings() {
        return jdbc.update("DELETE FROM professional_embeddings e WHERE NOT EXISTS "
                + "(SELECT 1 FROM professional_profiles p WHERE p.id = e.profile_id AND p.active)");
    }

    private static IndexSource mapSource(java.sql.ResultSet rs) throws SQLException {
        return new IndexSource(rs.getLong(1), rs.getBoolean(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8));
    }

    private static Array ids(Connection con, Collection<Long> values) throws SQLException {
        return con.createArrayOf("bigint", values.toArray());
    }
}
