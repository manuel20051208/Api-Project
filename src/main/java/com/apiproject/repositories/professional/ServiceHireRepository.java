package com.apiproject.repositories.professional;

import com.apiproject.entities.professional.ServiceHire;
import com.apiproject.enums.HireStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceHireRepository extends JpaRepository<ServiceHire, Long> {
    Page<ServiceHire> findByClientIdOrderByCreatedAtDesc(Long clientId, Pageable pageable);

    Page<ServiceHire> findByClientIdAndStatusOrderByCreatedAtDesc(Long clientId, HireStatus status, Pageable pageable);

    Page<ServiceHire> findByProfileIdOrderByCreatedAtDesc(Long profileId, Pageable pageable);

    Page<ServiceHire> findByProfileIdAndStatusOrderByCreatedAtDesc(Long profileId, HireStatus status, Pageable pageable);
}
