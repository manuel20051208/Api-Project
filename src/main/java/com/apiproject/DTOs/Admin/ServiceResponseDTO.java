package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.entities.admin.ServiceOffered;

/** Devolvemos el servicio ofrecido con su precio y unidad de cobro. */
public record ServiceResponseDTO(
        Long id,
        String nameOfService,
        BigDecimal valueOfService,
        String descriptionOfService,
        Long userAdminId,
        String priceUnit
) {
    public static ServiceResponseDTO fromEntity(ServiceOffered serviceOffered) {
        return new ServiceResponseDTO(
                serviceOffered.getId(),
                serviceOffered.getNameOfService(),
                serviceOffered.getValueOfService(),
                serviceOffered.getDescriptionOfService(),
                serviceOffered.getUserAdmin() != null ? serviceOffered.getUserAdmin().getId() : null,
                serviceOffered.getPriceUnit()
        );
    }
}
