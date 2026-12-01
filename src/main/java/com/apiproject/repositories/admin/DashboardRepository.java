package com.apiproject.repositories.admin;

import com.apiproject.entities.general.Sale;
import com.apiproject.repositories.projection.DashboardProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

@org.springframework.stereotype.Repository
public interface DashboardRepository extends Repository<Sale, Integer> {

    @Query(value = """
        SELECT
            user_id, month_number, sales_year, month_name,
            monthly_total, number_of_products, count_clients,
            SUM(monthly_total)      OVER (PARTITION BY user_id) AS total_sales,
            -- number_of_products es el catalogo (igual en cada mes): sumarlo lo multiplicaba por los meses
            MAX(number_of_products) OVER (PARTITION BY user_id) AS total_products,
            -- clientes distintos del anio (sumar los de cada mes contaba doble al que compra en 2 meses)
            (SELECT COUNT(DISTINCT x.client_id)
             FROM (SELECT client_id FROM sales
                   WHERE user_id = :userId AND status <> 'CANCELLED'
                     AND EXTRACT(YEAR FROM created_at) = EXTRACT(YEAR FROM CURRENT_DATE)
                   UNION
                   SELECT client_id FROM sh_sales
                   WHERE user_id = :userId AND status <> 'CANCELLED'
                     AND EXTRACT(YEAR FROM created_at) = EXTRACT(YEAR FROM CURRENT_DATE)) x) AS total_clients
        FROM view_of_dashboard
        WHERE user_id = :userId
        ORDER BY sales_year, month_number
        """, nativeQuery = true)
    List<DashboardProjection> findByUserId(@Param("userId") Long userId);
}
