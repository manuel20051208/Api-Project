package com.apiproject.repositories.professional;

import com.apiproject.entities.professional.ServiceHire;
import com.apiproject.enums.HireStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** Consultamos contrataciones de servicios y bloqueamos sus filas cuando una operación puede cruzarse con otra. */
public interface ServiceHireRepository extends JpaRepository<ServiceHire, Long> {
    @Query(value = "SELECT * FROM service_hires WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<ServiceHire> findLocked(@Param("id") Long id);

    @Query(value = "SELECT count(*) FROM service_hires WHERE client_id = :clientId AND profile_id = :profileId AND status = 'PENDING'", nativeQuery = true)
    long countPending(@Param("clientId") Long clientId, @Param("profileId") Long profileId);
    Page<ServiceHire> findByClientIdOrderByCreatedAtDesc(Long clientId, Pageable pageable);

    Page<ServiceHire> findByClientIdAndStatusOrderByCreatedAtDesc(Long clientId, HireStatus status, Pageable pageable);

    Page<ServiceHire> findByProfileIdOrderByCreatedAtDesc(Long profileId, Pageable pageable);

    Page<ServiceHire> findByProfileIdAndStatusOrderByCreatedAtDesc(Long profileId, HireStatus status, Pageable pageable);
}
