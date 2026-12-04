package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;

public record ProfessionalOfferingDTO(Long id, String title, String description, BigDecimal priceFrom, String priceUnit) {}
