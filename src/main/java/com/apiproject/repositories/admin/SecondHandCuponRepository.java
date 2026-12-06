package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.SecondHandCupon;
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

/** Consultamos cupones de segunda mano para validar su estado antes de usarlos. */
@Repository
public interface SecondHandCuponRepository extends JpaRepository<SecondHandCupon, Long> {

    /** Lista los cupones SH de un admin con sus productos aplicados (agregados con string_agg). */
    @Query(value = """
            SELECT c.id,
                   c.sh_cupon_code AS cupon_code,
                   c.cupon_date_limit,
                   c.discount,
                   c.quantity,
                   c.start_date,
                   c.applies_to_all,
                   u.id AS owner_id,
                   COALESCE(string_agg(DISTINCT p.name, ', '), '') AS applied_products,
                   COALESCE(string_agg(DISTINCT spca.sh_product_id::TEXT, ','), '') AS applied_product_ids
            FROM secondhand_cupons c
                     JOIN users u ON u.id = c.user_id
                     LEFT JOIN secondhand_product_cupons_applied spca ON spca.sh_cupons_id = c.id
                     LEFT JOIN secondhand_product p ON p.id = spca.sh_product_id
            WHERE c.user_id = :adminId
            GROUP BY c.id, u.id
            ORDER BY c.id DESC
            """, nativeQuery = true)
    List<CuponAdminProjection> findAllByOwner(@Param("adminId") Long adminId);

    @Query(value = "SELECT * FROM secondhand_cupons WHERE LOWER(sh_cupon_code) = LOWER(:code) LIMIT 1", nativeQuery = true)
    Optional<SecondHandCupon> findByCodeIgnoreCase(@Param("code") String code);

    // LOCK para operaciones de escritura no concurrentes
    @Query(value = "SELECT * FROM secondhand_cupons WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<SecondHandCupon> lockById(@Param("id") Long id);

    // LOCK por código: evita el doble canje en compras simultáneas
    @Query(value = "SELECT * FROM secondhand_cupons WHERE LOWER(sh_cupon_code) = LOWER(:code) FOR UPDATE", nativeQuery = true)
    Optional<SecondHandCupon> lockByCode(@Param("code") String code);

    // La compra busca el cupon solo por codigo (sin tienda): el codigo debe ser unico global.
    boolean existsByShCuponCodeIgnoreCase(String shCuponCode);

    boolean existsByShCuponCodeIgnoreCaseAndIdNot(String shCuponCode, Long id);

    /** Devuelve el cupón SH si está vigente, con usos y vinculado a ese producto SH. */
    @Query(value = """
            SELECT c.id AS cupon_id, c.discount AS discount
            FROM secondhand_cupons c
                     JOIN secondhand_product p ON p.id = :productId
            WHERE LOWER(c.sh_cupon_code) = LOWER(:code)
              AND p.id_users = c.user_id
              AND (c.applies_to_all = TRUE OR EXISTS (
                  SELECT 1 FROM secondhand_product_cupons_applied spca
                  WHERE spca.sh_cupons_id = c.id AND spca.sh_product_id = p.id))
              AND (c.start_date IS NULL OR c.start_date <= :now)
              AND c.cupon_date_limit >= :now
              AND (c.quantity IS NULL OR c.quantity > 0)
            LIMIT 1
            """, nativeQuery = true)
    Optional<CuponUsageProjection> findValidForShProduct(
            @Param("code") String code,
            @Param("productId") Long productId,
            @Param("now") LocalDateTime now);

    // where quantity > 0 hace el descuento atómico: 0 filas afectadas = cupón agotado
    @Modifying
    @Transactional
    @Query(value = "UPDATE secondhand_cupons SET quantity = quantity - 1 WHERE id = :id AND (quantity IS NULL OR quantity > 0)", nativeQuery = true)
    int decrementQuantity(@Param("id") Long id);

    // Inverso de decrementQuantity (cancelacion total de la venta): devuelve 1 uso. Si quantity es NULL (ilimitado) no toca nada.
    @Modifying
    @Transactional
    @Query(value = "UPDATE secondhand_cupons SET quantity = quantity + 1 WHERE id = :id AND quantity IS NOT NULL", nativeQuery = true)
    int incrementQuantity(@Param("id") Long id);
}
