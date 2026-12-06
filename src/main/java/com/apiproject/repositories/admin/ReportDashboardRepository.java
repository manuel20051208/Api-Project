package com.apiproject.repositories.admin;


import com.apiproject.entities.admin.ReportDashboard;
import com.apiproject.repositories.projection.ReportDashboardProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** Sacamos las filas de ventas que alimentan los reportes Excel y PDF. */
public interface ReportDashboardRepository extends
        Repository<ReportDashboard, Integer> {

    @Query(value = """
            SELECT *
            FROM report_view_dashboard
            WHERE user_id = :user_id
            """, nativeQuery = true)
    List<ReportDashboardProjection> findAllDashboard(@Param("user_id") Long user_id);

    /** Igual que findAllDashboard pero solo los items con fecha en [from, to). */
    @Query(value = """
            SELECT *
            FROM report_view_dashboard
            WHERE user_id = :user_id
              AND date >= :from AND date < :to
            ORDER BY date
            """, nativeQuery = true)
    List<ReportDashboardProjection> findAllDashboardBetween(@Param("user_id") Long user_id,
                                                            @Param("from") LocalDateTime from,
                                                            @Param("to") LocalDateTime to);
}
