package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Recibimos la calificacion y comentario de una contratacion terminada. */
public record HireReviewRequestDTO(
        @NotNull @Min(1) @Max(5) Integer rating,
        @Size(max = 1000) String comment
) {}
