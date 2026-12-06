package com.apiproject.repositories.general;

import com.apiproject.entities.general.ProductFavorite;
import com.apiproject.repositories.projection.ProductFavoriteProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Traemos los favoritos del cliente y evitamos duplicados al guardarlos. */
public interface ProductFavoriteRepository extends JpaRepository<ProductFavorite, Long> {

    /** Favoritos del cliente con la primera imagen (menor display_order) de cada producto. */
    @Query(value = """
            SELECT p.id AS product_id,
                   p.name AS name,
                   p.price AS price,
                   p.category AS category,
                   p.stock AS stock,
                   p.active AS active,
                   p.id_users AS store_id,
                   (SELECT pi.url FROM product_image pi
                     WHERE pi.product_id = p.id
                     ORDER BY pi.display_order NULLS LAST, pi.id
                     LIMIT 1) AS image_url,
                   f.created_at AS added_at
            FROM product_favorites f
                 JOIN products p ON p.id = f.product_id
            WHERE f.client_id = :clientId
            ORDER BY f.created_at DESC, f.id DESC
            """,
            countQuery = "SELECT COUNT(*) FROM product_favorites WHERE client_id = :clientId",
            nativeQuery = true)
    Page<ProductFavoriteProjection> findByClientId(@Param("clientId") Long clientId, Pageable pageable);

    @Query(value = "SELECT product_id FROM product_favorites WHERE client_id = :clientId ORDER BY created_at DESC, id DESC",
            nativeQuery = true)
    List<Long> findProductIdsByClientId(@Param("clientId") Long clientId);

    /** Idempotente: marcar dos veces no duplica ni falla. Devuelve 1 si se creo, 0 si ya existia. */
    @Modifying
    @Query(value = """
            INSERT INTO product_favorites (client_id, product_id, created_at)
            VALUES (:clientId, :productId, CURRENT_TIMESTAMP)
            ON CONFLICT (client_id, product_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("clientId") Long clientId, @Param("productId") Long productId);

    @Modifying
    @Query(value = "DELETE FROM product_favorites WHERE client_id = :clientId AND product_id = :productId",
            nativeQuery = true)
    int deleteByClientAndProduct(@Param("clientId") Long clientId, @Param("productId") Long productId);
}
