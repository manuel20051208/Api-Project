package com.apiproject.repositories.search;

import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.services.search.QueryExpansion;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Consultas de la busqueda que no son vectoriales: texto difuso (pg_trgm), datos de las tarjetas de
 * resultado y el texto de cada producto para embeber. Productos nuevos y de segunda mano juntos,
 * distinguidos por product_type (NEW / SECOND_HAND) porque sus ids chocan.
 */
@Repository
@RequiredArgsConstructor
public class ProductSearchRepository {

    private final JdbcTemplate jdbc;

    public record Key(String productType, Long productId) {
    }

    public record TextMatch(String productType, Long productId, double score) {
    }

    /** Lo que se embebe de un producto. active=false (o borrado) = sacarlo del indice. */
    public record IndexSource(String productType, Long productId, boolean active, String name,
                              String category, String description) {
    }

    /**
     * Busqueda por palabras: coincidencia parcial (ILIKE) en nombre, categoria y descripcion, o nombre
     * parecido con errores de tipeo (word_similarity de pg_trgm, umbral por defecto 0.6 del operador
     * {@code <%}). Score 0..1: pesa mas el nombre que la descripcion.
     */
    public List<TextMatch> textSearch(String query, Collection<Long> adminIds, int k) {
        return textSearch(query, adminIds, k, "ALL", null);
    }

    public List<TextMatch> textSearch(String query, Collection<Long> adminIds, int k,
                                      String productType, String category) {
        if (adminIds != null && adminIds.isEmpty()) {
            return List.of();
        }
        String q = query.toLowerCase();
        String like = "%" + escapeLike(q) + "%";
        String[] expanded = QueryExpansion.categories(q).toArray(String[]::new);
        String storeFilterNew = adminIds == null ? "" : " AND p.id_users = ANY(?)";
        String storeFilterSh = adminIds == null ? "" : " AND s.id_users = ANY(?)";
        String sql = """
                SELECT product_type, product_id, score FROM (
                    SELECT 'NEW' AS product_type, p.id AS product_id,
                           GREATEST(word_similarity(?, LOWER(p.name)),
                                    CASE WHEN LOWER(p.name) LIKE ? ESCAPE '\\' THEN 0.9 ELSE 0 END,
                                    CASE WHEN LOWER(p.category) LIKE ? ESCAPE '\\' THEN 0.6 ELSE 0 END,
                                    CASE WHEN LOWER(p.category) = ANY(?) THEN 0.6 ELSE 0 END,
                                    CASE WHEN LOWER(p.description) LIKE ? ESCAPE '\\' THEN 0.5 ELSE 0 END) AS score
                    FROM products p
                    WHERE p.active%s AND ? AND (CAST(? AS text) IS NULL OR LOWER(p.category) = ?)
                      AND (LOWER(p.name) LIKE ? ESCAPE '\\' OR LOWER(p.category) LIKE ? ESCAPE '\\'
                           OR LOWER(p.description) LIKE ? ESCAPE '\\' OR ? <%% LOWER(p.name)
                           OR LOWER(p.category) = ANY(?))
                    UNION ALL
                    SELECT 'SECOND_HAND', s.id,
                           GREATEST(word_similarity(?, LOWER(s.name)),
                                    CASE WHEN LOWER(s.name) LIKE ? ESCAPE '\\' THEN 0.9 ELSE 0 END,
                                    CASE WHEN LOWER(s.category) LIKE ? ESCAPE '\\' THEN 0.6 ELSE 0 END,
                                    CASE WHEN LOWER(s.category) = ANY(?) THEN 0.6 ELSE 0 END,
                                    CASE WHEN LOWER(s.description) LIKE ? ESCAPE '\\' THEN 0.5 ELSE 0 END)
                    FROM secondhand_product s
                    WHERE s.active%s AND ? AND (CAST(? AS text) IS NULL OR LOWER(s.category) = ?)
                      AND EXISTS (SELECT 1 FROM secondhand_product_images i WHERE i.product_id = s.id)
                      AND (LOWER(s.name) LIKE ? ESCAPE '\\' OR LOWER(s.category) LIKE ? ESCAPE '\\'
                           OR LOWER(s.description) LIKE ? ESCAPE '\\' OR ? <%% LOWER(s.name)
                           OR LOWER(s.category) = ANY(?))
                ) t
                ORDER BY score DESC, product_id DESC
                LIMIT ?
                """.formatted(storeFilterNew, storeFilterSh);
        return jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            int i = 1;
            for (int part = 0; part < 2; part++) {
                ps.setString(i++, q);
                ps.setString(i++, like);
                ps.setString(i++, like);
                ps.setArray(i++, con.createArrayOf("text", expanded));
                ps.setString(i++, like);
                if (adminIds != null) {
                    ps.setArray(i++, bigintArray(con, adminIds));
                }
                ps.setBoolean(i++, "ALL".equals(productType) || (part == 0 ? "NEW" : "SECOND_HAND").equals(productType));
                ps.setString(i++, category == null ? null : category.toLowerCase());
                ps.setString(i++, category == null ? null : category.toLowerCase());
                ps.setString(i++, like);
                ps.setString(i++, like);
                ps.setString(i++, like);
                ps.setString(i++, q);
                ps.setArray(i++, con.createArrayOf("text", expanded));
            }
            ps.setInt(i, k);
            return ps;
        }, (rs, row) -> new TextMatch(rs.getString(1), rs.getLong(2), Math.min(1.0, rs.getDouble(3))));
    }

    /**
     * Datos de las tarjetas: una consulta por tipo (no N+1). La imagen es la primera por display_order.
     * description recortada a 200 caracteres. Score/matchedBy los completa el motor.
     * Tiendas con el modulo TIENDA apagado (V29) no devuelven tarjeta, asi que sus productos no salen.
     */
    public Map<Key, ProductSearchHitDTO> cards(Collection<Key> keys) {
        Map<Key, ProductSearchHitDTO> out = new HashMap<>();
        List<Long> newIds = keys.stream().filter(k -> ProductSearchHitDTO.NEW.equals(k.productType()))
                .map(Key::productId).toList();
        List<Long> shIds = keys.stream().filter(k -> ProductSearchHitDTO.SECOND_HAND.equals(k.productType()))
                .map(Key::productId).toList();
        if (!newIds.isEmpty()) {
            loadCards(ProductSearchHitDTO.NEW, """
                    SELECT p.id, p.name, p.category, LEFT(p.description, 200), p.price, p.stock,
                           (SELECT i.url FROM product_image i WHERE i.product_id = p.id
                            ORDER BY i.display_order NULLS LAST, i.id LIMIT 1),
                           u.id, u.business_name
                    FROM products p LEFT JOIN users u ON u.id = p.id_users
                    WHERE p.id = ANY(?) AND COALESCE(u.store_enabled, TRUE)
                    """, newIds, out);
        }
        if (!shIds.isEmpty()) {
            loadCards(ProductSearchHitDTO.SECOND_HAND, """
                    SELECT s.id, s.name, s.category, LEFT(s.description, 200), s.price, s.stock,
                           (SELECT i.url FROM secondhand_product_images i WHERE i.product_id = s.id
                            ORDER BY i.display_order NULLS LAST, i.id LIMIT 1),
                           u.id, u.business_name
                    FROM secondhand_product s LEFT JOIN users u ON u.id = s.id_users
                    WHERE s.id = ANY(?) AND COALESCE(u.store_enabled, TRUE)
                    """, shIds, out);
        }
        return out;
    }

    private void loadCards(String type, String sql, List<Long> ids, Map<Key, ProductSearchHitDTO> out) {
        jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setArray(1, bigintArray(con, ids));
            return ps;
        }, rs -> {
            long id = rs.getLong(1);
            Long adminId = rs.getObject(8, Long.class);
            Integer stock = rs.getObject(6, Integer.class);
            out.put(new Key(type, id), new ProductSearchHitDTO(type, id, rs.getString(2), rs.getString(3),
                    rs.getString(4), rs.getBigDecimal(5), stock, rs.getString(7), adminId, rs.getString(9), 0, null));
        });
    }

    /** Texto de un producto para (re)embeberlo; null si ya no existe. */
    public IndexSource indexSource(String productType, Long productId) {
        String table = tableFor(productType);
        List<IndexSource> rows = jdbc.query(
                "SELECT id, active, name, category, description FROM " + table + " WHERE id = ?",
                (rs, i) -> new IndexSource(productType, rs.getLong(1), rs.getBoolean(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)), productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** Recorrido por paginas (keyset por id) de los productos ACTIVOS de un tipo, para el reindexado. */
    public List<IndexSource> activePage(String productType, long afterId, int size, Long adminId) {
        String table = tableFor(productType);
        String byAdmin = adminId == null ? "" : " AND id_users = " + adminId.longValue();
        return jdbc.query("SELECT id, active, name, category, description FROM " + table
                        + " WHERE active AND id > ?" + byAdmin + " ORDER BY id LIMIT ?",
                (rs, i) -> new IndexSource(productType, rs.getLong(1), rs.getBoolean(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)), afterId, size);
    }

    /** Embeddings de productos que ya no estan activos (o ya no existen): se borran en el reindexado. */
    public int deleteOrphanEmbeddings() {
        return jdbc.update("""
                DELETE FROM product_embeddings e
                WHERE (e.product_type = 'NEW' AND NOT EXISTS
                        (SELECT 1 FROM products p WHERE p.id = e.product_id AND p.active))
                   OR (e.product_type = 'SECOND_HAND' AND NOT EXISTS
                        (SELECT 1 FROM secondhand_product s WHERE s.id = e.product_id AND s.active))
                """);
    }

    private static String tableFor(String productType) {
        return switch (productType) {
            case ProductSearchHitDTO.NEW -> "products";
            case ProductSearchHitDTO.SECOND_HAND -> "secondhand_product";
            default -> throw new IllegalArgumentException("productType desconocido: " + productType);
        };
    }

    private static Array bigintArray(Connection con, Collection<Long> ids) throws SQLException {
        return con.createArrayOf("bigint", new ArrayList<>(ids).stream().filter(Objects::nonNull).toArray());
    }

    /** % y _ que escribe el usuario son texto, no comodines. */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
