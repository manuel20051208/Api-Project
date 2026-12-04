package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Un servicio del profesional: "Mantenimiento de aire acondicionado", desde 80000 por VISIT. */
public record ProfessionalOfferingRequestDTO(
        @NotBlank @Size(max = 80) String title,
        @Size(max = 500) String description,
        /** obligatorio y > 0 (V29: es el valueOfService del catalogo de servicios) */
        @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal priceFrom,
        /** HOUR | JOB | VISIT (default JOB) */
        @Pattern(regexp = "HOUR|JOB|VISIT") String priceUnit
) {}
