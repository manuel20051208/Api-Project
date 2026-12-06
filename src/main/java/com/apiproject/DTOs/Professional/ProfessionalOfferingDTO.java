package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;

/** Devolvemos un servicio del profesional con el precio desde el que lo ofrece. */
public record ProfessionalOfferingDTO(Long id, String title, String description, BigDecimal priceFrom, String priceUnit) {}
