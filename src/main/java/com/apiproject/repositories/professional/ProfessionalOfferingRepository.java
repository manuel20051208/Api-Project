package com.apiproject.repositories.professional;

import com.apiproject.entities.professional.ProfessionalOffering;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProfessionalOfferingRepository extends JpaRepository<ProfessionalOffering, Long> {
    List<ProfessionalOffering> findByProfileIdAndActiveTrueOrderByIdAsc(Long profileId);

    Optional<ProfessionalOffering> findByIdAndProfileId(Long id, Long profileId);

    long countByProfileIdAndActiveTrue(Long profileId);
}
