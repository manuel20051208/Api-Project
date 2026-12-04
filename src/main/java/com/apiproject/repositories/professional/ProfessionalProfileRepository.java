package com.apiproject.repositories.professional;

import com.apiproject.entities.professional.ProfessionalProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProfessionalProfileRepository extends JpaRepository<ProfessionalProfile, Long> {
    Optional<ProfessionalProfile> findByClientId(Long clientId);

    Optional<ProfessionalProfile> findByIdAndActiveTrue(Long id);
}
