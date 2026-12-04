package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

/** PUT /api/professionals/me: crea o actualiza el perfil profesional del cliente del JWT. */
public record ProfessionalProfileRequestDTO(
        @NotBlank @Size(max = 80) String displayName,
        @NotBlank @Size(max = 120) String headline,
        @Size(max = 1000) String bio,
        @NotBlank @Size(max = 40) String category,
        @Size(max = 20) List<@NotBlank @Size(max = 40) String> skills,
        @Min(0) @Max(80) Integer yearsExperience,
        @DecimalMin("0") BigDecimal hourlyRate,
        @Size(max = 500) String photo,
        @Size(max = 20) String phone,
        @Size(max = 255) String address,
        @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
        /** default 10, (0, 100] */
        @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") BigDecimal serviceRadiusKm,
        /** default true */
        Boolean available
) {}
