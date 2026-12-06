package com.apiproject.repositories.general;

import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.Product;
import io.micrometer.common.lang.NonNull;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Consultamos productos y bloqueamos sus filas cuando una operación puede cruzarse con otra. */
@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {
    Optional<Product> findByNameIgnoreCase(String name);

    List<Product> findAllByCategoryIgnoreCase(String category);

    @Query(
            value = "SELECT p.id FROM Product p WHERE p.active = true AND p.userAdmin.storeEnabled = true",
            countQuery = "SELECT COUNT(p) FROM Product p WHERE p.active = true AND p.userAdmin.storeEnabled = true"
    )
    Page<Long> findActiveProductIds(Pageable pageable);

    Optional<Product> findById(Long id);

    boolean existsByIdAndUserAdmin_Id(Long id, Long userAdminId);

    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.images WHERE p.userAdmin.id = :userAdminId")
    List<Product> findAllByUserAdminIdWithImages(@Param("userAdminId") Long userAdminId);

    @Query("SELECT DISTINCT p FROM Product p JOIN FETCH p.images WHERE p.userAdmin.id = :userAdminId")
    List<Product> findAllWithImagesByUserAdminId(@Param("userAdminId") Long userAdminId);

    @Query("SELECT DISTINCT p FROM Product p JOIN FETCH p.images WHERE p.active = true AND p.userAdmin.storeEnabled = true ORDER BY p.name ASC")
    List<Product> findAllActiveWithImages();

    /** Catalogo publico por categoria: solo activos y con al menos una imagen (JOIN, no LEFT JOIN). */
    @Query("SELECT DISTINCT p FROM Product p JOIN FETCH p.images WHERE p.active = true AND p.userAdmin.storeEnabled = true AND LOWER(p.category) = LOWER(:category) ORDER BY p.name ASC")
    List<Product> findAllByCategoryIgnoreCaseWithImages(@Param("category") String category);

    /** Pagina de ids del catalogo por categoria (activos con imagen); las imagenes se cargan aparte. */
    @Query(value = """
            SELECT p.id FROM Product p
            WHERE p.active = true AND p.userAdmin.storeEnabled = true AND LOWER(p.category) = LOWER(:category)
              AND EXISTS (SELECT 1 FROM ProductImage i WHERE i.product = p)
            ORDER BY p.name ASC, p.id ASC
            """, countQuery = """
            SELECT COUNT(p) FROM Product p
            WHERE p.active = true AND p.userAdmin.storeEnabled = true AND LOWER(p.category) = LOWER(:category)
              AND EXISTS (SELECT 1 FROM ProductImage i WHERE i.product = p)
            """)
    Page<Long> findActiveIdsByCategory(@Param("category") String category, Pageable pageable);

    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.images WHERE LOWER(p.name) = LOWER(:name)")
    Optional<Product> findByNameIgnoreCaseWithImages(@Param("name") String name);

    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.images WHERE p.id = :id")
    Optional<Product> findByIdWithImages(@Param("id") Long id);

    @Query("SELECT DISTINCT p FROM Product p LEFT JOIN FETCH p.images WHERE p.id IN :ids")
    List<Product> findAllWithImagesByIdIn(@Param("ids") List<Long> ids);

    /**
     * IDs de los productos relacionados: activos, con al menos una imagen, de la misma categoria (sin distinguir
     * mayusculas/minusculas) y del mismo admin dueno, excluyendo el producto de origen.
     * El LIMIT se aplica en la base con el {@link Pageable} (patron de {@code findActiveProductIds}),
     * para no paginar en memoria sobre un JOIN FETCH de colecciones.
     */
    @Query("""
            SELECT p.id FROM Product p
            WHERE p.active = true
              AND EXISTS (SELECT 1 FROM ProductImage i WHERE i.product = p)
              AND p.userAdmin.id = :adminId
              AND p.id <> :productId
              AND LOWER(p.category) = LOWER(:category)
            ORDER BY p.name ASC
            """)
    List<Long> findRelatedProductIds(
            @Param("category") String category,
            @Param("adminId") Long adminId,
            @Param("productId") Long productId,
            Pageable pageable);

    // Bloqueamos las filas para que dos operaciones no las cambien al mismo tiempo. El ORDER BY
    // fija el orden de bloqueo: dos compras con los mismos productos no se cruzan (sin deadlock).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id IN :ids ORDER BY p.id")
    List<Product> findAllByIdInForUpdate(@Param("ids") List<Long> ids);

    @Query(value = "SELECT * FROM users u LEFT JOIN products p ON u.id = p.id_users " +
            "WHERE u.id = :userId LIMIT 1", nativeQuery = true)
    Optional<UserAdmin> findUserAdminByProductId(@Param("userId") Long userId);

    Optional<Product> getProductById(Long productId);

    @Transactional
    @Modifying
    void deleteById(@NonNull Long id);
}