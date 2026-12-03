package com.apiproject.repositories.search;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Acceso a product_embeddings (V25) con SQL directo: los operadores de pgvector ({@code <=>}) y el
 * tipo vector no pasan bien por JPA. Los vectores viajan como texto {@code '[0.1,0.2,...]'} y se
 * castean a vector en la consulta.
 * <p>
 * Si el servidor no tiene pgvector la tabla no existe: quien llama debe preguntar antes
 * {@link #tableExists()} (lo hace {@code VectorStoreStatus}).
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class ProductEmbeddingRepository {

    private final JdbcTemplate jdbc;

    /** Un vecino: producto y similitud coseno (1 = identico, 0 = nada que ver). */
    public record VectorMatch(String productType, Long productId, double similarity) {
    }

    /** Lo guardado para un producto: para saber si hay que recalcularlo. */
    public record StoredEmbedding(String contentHash, String model) {
    }

    public boolean tableExists() {
        Boolean exists = jdbc.queryForObject("SELECT to_regclass('public.product_embeddings') IS NOT NULL", Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    public StoredEmbedding find(String productType, Long productId) {
        List<StoredEmbedding> rows = jdbc.query(
                "SELECT content_hash, model FROM product_embeddings WHERE product_type = ? AND product_id = ?",
                (rs, i) -> new StoredEmbedding(rs.getString(1), rs.getString(2)), productType, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** content_hash de varios productos de un tipo en una sola consulta (reindexado por paginas). */
    public java.util.Map<Long, String> hashes(String productType, Collection<Long> productIds) {
        java.util.Map<Long, String> out = new java.util.HashMap<>();
        if (productIds.isEmpty()) {
            return out;
        }
        jdbc.query(con -> {
            var ps = con.prepareStatement(
                    "SELECT product_id, content_hash FROM product_embeddings WHERE product_type = ? AND product_id = ANY(?)");
            ps.setString(1, productType);
            ps.setArray(2, con.createArrayOf("bigint", productIds.toArray()));
            return ps;
        }, rs -> {
            out.put(rs.getLong(1), rs.getString(2));
        });
        return out;
    }

    public void upsert(String productType, Long productId, float[] embedding, String contentHash, String model) {
        jdbc.update("""
                INSERT INTO product_embeddings (product_type, product_id, embedding, content_hash, model, updated_at)
                VALUES (?, ?, CAST(? AS vector), ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (product_type, product_id) DO UPDATE
                SET embedding = EXCLUDED.embedding, content_hash = EXCLUDED.content_hash,
                    model = EXCLUDED.model, updated_at = EXCLUDED.updated_at
                """, productType, productId, toLiteral(embedding), contentHash, model);
    }

    public int delete(String productType, Long productId) {
        return jdbc.update("DELETE FROM product_embeddings WHERE product_type = ? AND product_id = ?",
                productType, productId);
    }

    /**
     * Vecinos mas cercanos entre los productos ACTIVOS (SH: con al menos una imagen, como el catalogo
     * publico de segunda mano).
     * <ul>
     *   <li>Sin filtro de tiendas: usa el indice HNSW ({@code ORDER BY embedding <=> q}) con
     *       {@code hnsw.ef_search} >= k para no perder resultados; los inactivos se filtran despues,
     *       por eso se piden de mas.</li>
     *   <li>Con filtro de tiendas (busqueda cercana): primero los productos de esas tiendas y despues la
     *       distancia exacta sobre ellos. Con HNSW + filtro selectivo se perderian resultados; asi es exacto
     *       y barato (pocas tiendas).</li>
     * </ul>
     */
    public List<VectorMatch> nearest(float[] query, Collection<Long> adminIds, int k, double minSimilarity) {
        String vector = toLiteral(query);
        if (adminIds == null) {
            int fetch = Math.min(1000, k * 3);
            // SET LOCAL solo dura la transaccion de quien llama (readOnly del servicio)
            jdbc.execute("SET LOCAL hnsw.ef_search = " + Math.max(40, fetch));
            return jdbc.query("""
                    SELECT n.product_type, n.product_id, n.similarity FROM (
                        SELECT e.product_type, e.product_id, 1 - (e.embedding <=> CAST(? AS vector)) AS similarity
                        FROM product_embeddings e
                        ORDER BY e.embedding <=> CAST(? AS vector)
                        LIMIT ?
                    ) n
                    WHERE n.similarity >= ?
                      AND (   (n.product_type = 'NEW' AND EXISTS (
                                  SELECT 1 FROM products p WHERE p.id = n.product_id AND p.active))
                           OR (n.product_type = 'SECOND_HAND' AND EXISTS (
                                  SELECT 1 FROM secondhand_product s WHERE s.id = n.product_id AND s.active
                                  AND EXISTS (SELECT 1 FROM secondhand_product_images i WHERE i.product_id = s.id))))
                    ORDER BY n.similarity DESC
                    LIMIT ?
                    """, (rs, i) -> new VectorMatch(rs.getString(1), rs.getLong(2), rs.getDouble(3)),
                    vector, vector, fetch, minSimilarity, k);
        }
        if (adminIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    WITH candidates AS MATERIALIZED (
                        SELECT 'NEW' AS product_type, p.id AS product_id FROM products p
                        WHERE p.active AND p.id_users = ANY(?)
                        UNION ALL
                        SELECT 'SECOND_HAND', s.id FROM secondhand_product s
                        WHERE s.active AND s.id_users = ANY(?)
                          AND EXISTS (SELECT 1 FROM secondhand_product_images i WHERE i.product_id = s.id)
                    )
                    SELECT m.product_type, m.product_id, m.similarity FROM (
                        SELECT e.product_type, e.product_id, 1 - (e.embedding <=> CAST(? AS vector)) AS similarity
                        FROM candidates c
                        JOIN product_embeddings e ON e.product_type = c.product_type AND e.product_id = c.product_id
                    ) m
                    WHERE m.similarity >= ?
                    ORDER BY m.similarity DESC
                    LIMIT ?
                    """);
            Array ids = con.createArrayOf("bigint", adminIds.stream().filter(Objects::nonNull).toArray());
            ps.setArray(1, ids);
            ps.setArray(2, ids);
            ps.setString(3, vector);
            ps.setDouble(4, minSimilarity);
            ps.setInt(5, k);
            return ps;
        }, (rs, i) -> new VectorMatch(rs.getString(1), rs.getLong(2), rs.getDouble(3)));
    }

    /** {@code [0.1,0.2,...]}: formato de entrada de pgvector. */
    static String toLiteral(float[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }
}
