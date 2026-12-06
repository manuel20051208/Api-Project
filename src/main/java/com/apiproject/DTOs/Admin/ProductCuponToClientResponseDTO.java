package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Devolvemos el cupon de producto que le asignamos a un cliente. */
public record ProductCuponToClientResponseDTO(
        Long id,
        Long clientId,
        String clientName,
        String clientEmail,
        Long cuponId,
        String cuponCode,
        BigDecimal discount,
        LocalDateTime cuponDateLimit,
        Long productId,
        String productName,
        Integer usageLimit
) {
}
