package com.apiproject.repositories.professional;

import com.apiproject.entities.professional.ServiceHireReview;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Traemos las reseñas de contrataciones y evitamos dos para el mismo trabajo. */
public interface ServiceHireReviewRepository extends JpaRepository<ServiceHireReview, Long> {
    boolean existsByHireId(Long hireId);

    Page<ServiceHireReview> findByProfileIdOrderByCreatedAtDesc(Long profileId, Pageable pageable);
}
