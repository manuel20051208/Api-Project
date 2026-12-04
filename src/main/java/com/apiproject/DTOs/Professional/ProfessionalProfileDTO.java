package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Ficha del profesional (publica en GET /api/professionals/{id}; propia en GET /api/professionals/me). */
public record ProfessionalProfileDTO(
        Long id,
        Long clientId,
        String displayName,
        String headline,
        String bio,
        String category,
        List<String> skills,
        Integer yearsExperience,
        BigDecimal hourlyRate,
        String photo,
        String phone,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal serviceRadiusKm,
        boolean available,
        boolean active,
        LocalDateTime createdAt,
        List<ProfessionalOfferingDTO> services,
        ProfessionalTrustDTO trust
) {}
