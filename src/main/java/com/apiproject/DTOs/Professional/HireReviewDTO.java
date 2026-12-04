package com.apiproject.DTOs.Professional;

import java.time.LocalDateTime;

/** Resena verificada (viene de una contratacion completada). */
public record HireReviewDTO(
        Long id,
        Long hireId,
        Long profileId,
        Long clientId,
        String clientName,
        String clientPhoto,
        String serviceTitle,
        int rating,
        String comment,
        LocalDateTime createdAt
) {}
