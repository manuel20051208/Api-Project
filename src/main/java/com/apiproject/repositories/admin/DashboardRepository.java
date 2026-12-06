package com.apiproject.repositories.admin;

import com.apiproject.entities.general.Sale;
import com.apiproject.repositories.projection.DashboardProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** Sumamos las ventas del admin por mes para mostrar sus totales en el dashboard. */
public interface DashboardRepository extends Repository<Sale, Integer> {

    /**
     * Metricas mensuales del admin en [from, to) (ventas normales + segunda mano, netas de
     * reembolsos y sin las canceladas por completo; mismas reglas que view_of_dashboard).
     * Se calcula sobre las tablas y no sobre la vista porque la vista agrupa por mes y solo
     * el anio en curso: con un rango arbitrario hay que filtrar por fecha exacta antes de agrupar.
     * Una fila por mes (puede cruzar anios); los totales del rango van repetidos en cada fila.
     */
    @Query(value = """
        WITH all_sales AS (
            SELECT client_id, created_at, total_amount - refunded_amount AS net_amount
            FROM sales
            WHERE user_id = :userId AND status <> 'CANCELLED'
              AND created_at >= :from AND created_at < :to
            UNION ALL
            SELECT client_id, created_at, total_amount - refunded_amount AS net_amount
            FROM sh_sales
            WHERE user_id = :userId AND status <> 'CANCELLED'
              AND created_at >= :from AND created_at < :to
        ),
        monthly AS (
            SELECT EXTRACT(YEAR FROM created_at)::INTEGER  AS sales_year,
                   EXTRACT(MONTH FROM created_at)::INTEGER AS month_number,
                   INITCAP(TRIM(BOTH FROM TO_CHAR(MIN(created_at), 'TMMonth'))) AS month_name,
                   SUM(net_amount)::NUMERIC(14, 2) AS monthly_total,
                   COUNT(DISTINCT client_id)       AS count_clients
            FROM all_sales
            GROUP BY 1, 2
        ),
        -- catalogo ACTIVO (nuevos + segunda mano): no depende del rango
        catalog AS (
            SELECT (SELECT COUNT(*) FROM products p WHERE p.id_users = :userId AND p.active)
                 + (SELECT COUNT(*) FROM secondhand_product sp WHERE sp.id_users = :userId AND sp.active) AS n
        )
        SELECT CAST(:userId AS BIGINT) AS user_id,
               m.month_number, m.sales_year, m.month_name, m.monthly_total,
               c.n AS number_of_products,
               m.count_clients,
               SUM(m.monthly_total) OVER () AS total_sales,
               c.n AS total_products,
               -- clientes distintos del rango (sumar los de cada mes contaba doble)
               (SELECT COUNT(DISTINCT client_id) FROM all_sales) AS total_clients
        FROM monthly m
             CROSS JOIN catalog c
        ORDER BY m.sales_year, m.month_number
        """, nativeQuery = true)
    List<DashboardProjection> findByUserIdBetween(@Param("userId") Long userId,
                                                  @Param("from") LocalDateTime from,
                                                  @Param("to") LocalDateTime to);
}
