package com.apiproject.repositories.search;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Acceso directo a pgvector; se consulta solo cuando existe professional_embeddings. */
@Repository
@RequiredArgsConstructor
public class ProfessionalEmbeddingRepository {
    private final JdbcTemplate jdbc;

    public boolean tableExists() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regclass('public.professional_embeddings') IS NOT NULL", Boolean.class));
    }

    public Map<Long, String> hashes(Collection<Long> profileIds) {
        Map<Long, String> result = new HashMap<>();
        if (profileIds.isEmpty()) return result;
        jdbc.query(con -> {
            var ps = con.prepareStatement("SELECT profile_id, content_hash FROM professional_embeddings WHERE profile_id = ANY(?)");
            ps.setArray(1, con.createArrayOf("bigint", profileIds.toArray()));
            return ps;
        }, (RowCallbackHandler) rs -> result.put(rs.getLong(1), rs.getString(2)));
        return result;
    }

    public void upsert(Long profileId, float[] embedding, String contentHash, String model) {
        jdbc.update("""
                INSERT INTO professional_embeddings (profile_id, embedding, content_hash, model, updated_at)
                VALUES (?, CAST(? AS vector), ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (profile_id) DO UPDATE SET embedding = EXCLUDED.embedding,
                    content_hash = EXCLUDED.content_hash, model = EXCLUDED.model, updated_at = EXCLUDED.updated_at
                """, profileId, ProductEmbeddingRepository.toLiteral(embedding), contentHash, model);
    }

    public int delete(Long profileId) {
        return jdbc.update("DELETE FROM professional_embeddings WHERE profile_id = ?", profileId);
    }

    /** Distancia exacta sobre candidatos geograficos; HNSW filtrado podria omitirlos. */
    public List<Long> nearest(float[] vector, Collection<Long> profileIds, int k, double minSimilarity) {
        if (profileIds.isEmpty()) return List.of();
        return jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    SELECT e.profile_id FROM professional_embeddings e
                    JOIN professional_profiles p ON p.id = e.profile_id AND p.active
                    WHERE e.profile_id = ANY(?) AND 1 - (e.embedding <=> CAST(? AS vector)) >= ?
                    ORDER BY e.embedding <=> CAST(? AS vector), e.profile_id LIMIT ?
                    """);
            Array ids = con.createArrayOf("bigint", profileIds.toArray());
            String literal = ProductEmbeddingRepository.toLiteral(vector);
            ps.setArray(1, ids); ps.setString(2, literal); ps.setDouble(3, minSimilarity);
            ps.setString(4, literal); ps.setInt(5, k);
            return ps;
        }, (rs, row) -> rs.getLong(1));
    }
}
