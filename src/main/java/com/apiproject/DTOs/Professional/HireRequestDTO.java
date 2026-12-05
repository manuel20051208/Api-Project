package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** POST /api/professionals/{profileId}/hires: el cliente del JWT contrata al profesional. */
public record HireRequestDTO(
        /** opcional: uno de los servicios activos de ese profesional */
        Long professionalServiceId,
        @NotBlank @Size(max = 1000) String description,
        @Size(max = 255) String address,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
        /** opcional; si viene, en el futuro */
        LocalDateTime scheduledFor,
        /** V31 opcional: codigo de cupon de servicio del profesional (services_cupon de su admin) */
        @Size(max = 100) String cuponCode
) {}
