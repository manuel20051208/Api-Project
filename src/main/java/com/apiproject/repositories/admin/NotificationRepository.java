package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.apiproject.repositories.projection.ExpiringCouponProjection;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Traemos las notificaciones del admin por tramos y registramos cuáles ya leyó. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** Las mas nuevas primero; beforeId para paginar hacia atras (null = desde la ultima). */
    @Query(value = """
            SELECT * FROM notifications
            WHERE admin_id = :adminId AND (CAST(:beforeId AS BIGINT) IS NULL OR id < :beforeId)
            ORDER BY id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Notification> findLatest(@Param("adminId") Long adminId, @Param("beforeId") Long beforeId,
                                  @Param("limit") int limit);

    /** Las que llegaron despues de sinceId (para ponerse al dia tras reconectar el SSE), en orden. */
    @Query(value = """
            SELECT * FROM notifications
            WHERE admin_id = :adminId AND id > :sinceId
            ORDER BY id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<Notification> findSince(@Param("adminId") Long adminId, @Param("sinceId") Long sinceId,
                                 @Param("limit") int limit);

    long countByAdminIdAndReadAtIsNull(Long adminId);

    // Marcamos como leído solo lo que pertenece al usuario indicado.
    @Modifying
    @Query(value = "UPDATE notifications SET read_at = :now WHERE id = :id AND admin_id = :adminId AND read_at IS NULL",
            nativeQuery = true)
    int markRead(@Param("id") Long id, @Param("adminId") Long adminId, @Param("now") LocalDateTime now);

    // Marcamos como leído solo lo que pertenece al usuario indicado.
    @Modifying
    @Query(value = "UPDATE notifications SET read_at = :now WHERE admin_id = :adminId AND read_at IS NULL",
            nativeQuery = true)
    int markAllRead(@Param("adminId") Long adminId, @Param("now") LocalDateTime now);

    boolean existsByIdAndAdminId(Long id, Long adminId);

    /** Cupones de las 3 clases cuyo vencimiento cae en ese dia. */
    @Query(value = """
            SELECT user_id AS admin_id, cupon_code AS code, 'producto' AS kind, cupon_date_limit AS date_limit
            FROM cupons WHERE CAST(cupon_date_limit AS DATE) = :day AND user_id IS NOT NULL
            UNION ALL
            SELECT user_id, sh_cupon_code, 'segunda mano', cupon_date_limit
            FROM secondhand_cupons WHERE CAST(cupon_date_limit AS DATE) = :day AND user_id IS NOT NULL
            UNION ALL
            SELECT user_id, service_cupon_code, 'servicio', cupon_date_limit
            FROM services_cupon WHERE CAST(cupon_date_limit AS DATE) = :day AND user_id IS NOT NULL
            """, nativeQuery = true)
    List<ExpiringCouponProjection> findCouponsExpiringOn(@Param("day") LocalDate day);

    /** true si el cliente ya tenia ventas (normales o SH) con la tienda antes de esta compra. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM sales    WHERE client_id = :clientId AND user_id = :adminId AND created_at < :before)
                OR EXISTS (SELECT 1 FROM sh_sales WHERE client_id = :clientId AND user_id = :adminId AND created_at < :before)
            """, nativeQuery = true)
    boolean clientBoughtBefore(@Param("clientId") Long clientId, @Param("adminId") Long adminId,
                               @Param("before") LocalDateTime before);
}
