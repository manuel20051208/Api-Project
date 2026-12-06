package com.apiproject.repositories.admin;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.apiproject.entities.admin.ServiceOffered;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Traemos los servicios de cada profesional y su catálogo activo paginado. */
@Repository
public interface ServiceOfferedRepository extends JpaRepository<ServiceOffered, Long> {

    @Query(value = "SELECT * FROM services_offered WHERE user_id = :adminId AND active ORDER BY id",
            countQuery = "SELECT COUNT(*) FROM services_offered WHERE user_id = :adminId AND active",
            nativeQuery = true)
    Page<ServiceOffered> findAllByOwner(@Param("adminId") Long adminId, Pageable pageable);

    @Query(value = """
            SELECT * FROM services_offered
            WHERE user_id = :adminId AND active
              AND (:search IS NULL OR LOWER(name_of_service) LIKE '%' || LOWER(:search) || '%')
            ORDER BY id
            """, countQuery = """
            SELECT COUNT(*) FROM services_offered
            WHERE user_id = :adminId AND active
              AND (:search IS NULL OR LOWER(name_of_service) LIKE '%' || LOWER(:search) || '%')
            """, nativeQuery = true)
    Page<ServiceOffered> findCatalogByOwner(@Param("adminId") Long adminId, @Param("search") String search,
                                            Pageable pageable);

    @Query(value = "SELECT COUNT(*) > 0 FROM services_offered WHERE id = :id AND user_id = :adminId", nativeQuery = true)
    boolean existsByIdAndOwner(@Param("id") Long id, @Param("adminId") Long adminId);

    // ---- perfil profesional del admin (V29: mismo catalogo) ----
    List<ServiceOffered> findByUserAdminIdAndActiveTrueOrderByIdAsc(Long adminId);

    Optional<ServiceOffered> findByIdAndUserAdminId(Long id, Long adminId);

    long countByUserAdminIdAndActiveTrue(Long adminId);
}
