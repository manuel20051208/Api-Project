package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * PUT /api/professionals/me: crea o actualiza el perfil profesional del ADMIN del JWT (V29).
 * Foto y telefono son los de la cuenta del admin (PATCH /api/user/upload-profile, /api/user/modify).
 * latitude/longitude/address son opcionales: si llegan, actualizan la ubicacion del negocio
 * (lo mismo que PUT /api/user/location); si no, se usa la que ya tiene (400 si no tiene ninguna).
 */
public record ProfessionalProfileRequestDTO(
        /** opcional: null = nombre del negocio */
        @Size(max = 80) String displayName,
        @NotBlank @Size(max = 120) String headline,
        @Size(max = 1000) String bio,
        @NotBlank @Size(max = 40) String category,
        @Size(max = 20) List<@NotBlank @Size(max = 40) String> skills,
        @Min(0) @Max(80) Integer yearsExperience,
        @DecimalMin("0") BigDecimal hourlyRate,
        @Size(max = 255) String address,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
        /** default 10, (0, 100] */
        @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") BigDecimal serviceRadiusKm,
        /** default true */
        Boolean available
) {}
