package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.ServiceCupon;
import com.apiproject.repositories.projection.CuponAdminProjection;
import com.apiproject.repositories.projection.CuponUsageProjection;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Consultamos cupones de servicios para validar su estado antes de usarlos. */
@Repository
public interface ServiceCuponRepository extends JpaRepository<ServiceCupon, Long> {

    /** Lista los cupones de servicio de un admin (sin productos vinculados; campos vacíos). */
    @Query(value = """
            SELECT c.id,
                   c.service_cupon_code AS cupon_code,
                   c.cupon_date_limit,
                   c.discount,
                   c.quantity,
                   c.start_date,
                   c.applies_to_all,
                   u.id AS owner_id,
                   '' AS applied_products,
                   '' AS applied_product_ids
            FROM services_cupon c
                     JOIN users u ON u.id = c.user_id
            WHERE c.user_id = :adminId
            ORDER BY c.id DESC
            """, nativeQuery = true)
    List<CuponAdminProjection> findAllByOwner(@Param("adminId") Long adminId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM services_cupon WHERE user_id = :ownerId AND LOWER(service_cupon_code) = LOWER(:code))", nativeQuery = true)
    boolean existsCodeForOwner(@Param("code") String code, @Param("ownerId") Long ownerId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM services_cupon WHERE user_id = :ownerId AND LOWER(service_cupon_code) = LOWER(:code) AND id <> :excludeId)", nativeQuery = true)
    boolean existsCodeForOwnerExceptId(@Param("code") String code, @Param("ownerId") Long ownerId, @Param("excludeId") Long excludeId);

    @Query(value = "SELECT * FROM services_cupon WHERE user_id = :ownerId AND LOWER(service_cupon_code) = LOWER(:code) LIMIT 1", nativeQuery = true)
    Optional<ServiceCupon> findByCodeAndOwner(@Param("code") String code, @Param("ownerId") Long ownerId);

    // Bloqueamos la fila para que dos operaciones no la cambien al mismo tiempo.
    @Query(value = "SELECT * FROM services_cupon WHERE user_id = :ownerId AND LOWER(service_cupon_code) = LOWER(:code) LIMIT 1 FOR UPDATE", nativeQuery = true)
    Optional<ServiceCupon> lockByCodeAndOwner(@Param("code") String code, @Param("ownerId") Long ownerId);

    // LOCK para operaciones de escritura no concurrentes
    @Query(value = "SELECT * FROM services_cupon WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<ServiceCupon> lockById(@Param("id") Long id);

    /** Devuelve el cupón si está vigente, con usos y pertenece a la tienda (ownerId). */
    @Query(value = """
            SELECT c.id AS cupon_id, c.discount AS discount
            FROM services_cupon c
                     JOIN users u ON u.id = c.user_id
            WHERE LOWER(c.service_cupon_code) = LOWER(:code)
              AND u.id = :ownerId
              AND c.cupon_date_limit >= :now
              AND (c.start_date IS NULL OR c.start_date <= :now)
              AND (c.quantity IS NULL OR c.quantity > 0)
            LIMIT 1
            """, nativeQuery = true)
    Optional<CuponUsageProjection> findValidForOwner(
            @Param("code") String code,
            @Param("ownerId") Long ownerId,
            @Param("now") LocalDateTime now);

    // where quantity > 0 hace el descuento atómico: 0 filas afectadas = cupón agotado
    @Modifying
    @Transactional
    @Query(value = "UPDATE services_cupon SET quantity = quantity - 1 WHERE id = :id AND (quantity IS NULL OR quantity > 0)", nativeQuery = true)
    int decrementQuantity(@Param("id") Long id);

    // Devolvemos una unidad cuando se revierte un canje de cantidad limitada.
    @Modifying
    @Transactional
    @Query(value = "UPDATE services_cupon SET quantity = quantity + 1 WHERE id = :id AND quantity IS NOT NULL", nativeQuery = true)
    int incrementQuantity(@Param("id") Long id);
}
