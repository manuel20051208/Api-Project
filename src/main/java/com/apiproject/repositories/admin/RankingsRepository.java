package com.apiproject.repositories.admin;

import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.entities.admin.UserAdmin;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** Traemos los mejores clientes y productos del admin, del histórico o del rango pedido. */
public interface RankingsRepository extends JpaRepository<UserAdmin, Long> {
    // ---- Historico completo: vistas materializadas (refresco cada 5 min) ----

    @Query(value =
            """
            SELECT * FROM three_best_clients
            WHERE user_id = :userId
            ORDER BY amount_of_buys DESC LIMIT 3
            """,nativeQuery = true)
    List<TheThreeBestClients> findAllByUser(Long userId);

    @Query(value =
            """
            SELECT * FROM three_best_products
            WHERE users_id = :userId
            ORDER BY amount_of_buys DESC LIMIT 3
            """,
            nativeQuery = true)
    List<TheThreeBestProducts> findAllByUserId(Long userId);

    // ---- Con rango [from, to): en vivo sobre las tablas (las materializadas no guardan fecha).
    //      Mismas reglas que three_best_*: normal + segunda mano, sin lo cancelado.
    //      Usa los indices (user_id, created_at) de V10. ----

    @Query(value =
            """
            SELECT c.id AS client_id,
                   CAST(:userId AS BIGINT) AS user_id,
                   c.full_name AS name,
                   COUNT(*) AS amount_of_buys
            FROM (
                SELECT client_id FROM sales
                WHERE user_id = :userId AND status <> 'CANCELLED'
                  AND created_at >= :from AND created_at < :to
                UNION ALL
                SELECT client_id FROM sh_sales
                WHERE user_id = :userId AND status <> 'CANCELLED'
                  AND created_at >= :from AND created_at < :to
            ) x
                 JOIN clients c ON c.id = x.client_id
            GROUP BY c.id, c.full_name
            ORDER BY amount_of_buys DESC, c.id
            LIMIT 3
            """, nativeQuery = true)
    List<TheThreeBestClients> findBestClientsBetween(@Param("userId") Long userId,
                                                     @Param("from") LocalDateTime from,
                                                     @Param("to") LocalDateTime to);

    @Query(value =
            """
            SELECT product_id, users_id, name, amount_of_buys, product_type
            FROM (
                SELECT p.id AS product_id, s.user_id AS users_id, p.name,
                       COUNT(*) AS amount_of_buys, 'NEW'::VARCHAR(12) AS product_type
                FROM sale_items si
                     JOIN sales s    ON s.id = si.sale_id
                     JOIN products p ON p.id = si.product_id
                WHERE s.user_id = :userId AND si.state IS DISTINCT FROM 'CANCELLED'
                  AND s.created_at >= :from AND s.created_at < :to
                GROUP BY p.id, s.user_id, p.name
                UNION ALL
                SELECT sp.id AS product_id, s.user_id AS users_id, sp.name,
                       COUNT(*) AS amount_of_buys, 'SECOND_HAND'::VARCHAR(12) AS product_type
                FROM sh_sales_item si
                     JOIN sh_sales s            ON s.id = si.sh_sale_id
                     JOIN secondhand_product sp ON sp.id = si.sh_product_id
                WHERE s.user_id = :userId AND si.state IS DISTINCT FROM 'CANCELLED'
                  AND s.created_at >= :from AND s.created_at < :to
                GROUP BY sp.id, s.user_id, sp.name
            ) t
            ORDER BY amount_of_buys DESC, product_type, product_id
            LIMIT 3
            """, nativeQuery = true)
    List<TheThreeBestProducts> findBestProductsBetween(@Param("userId") Long userId,
                                                       @Param("from") LocalDateTime from,
                                                       @Param("to") LocalDateTime to);
}
