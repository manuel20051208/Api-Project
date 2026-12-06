package com.apiproject.DTOs.General;

import java.math.BigDecimal;

/** Devolvemos el precio y subtotal de una linea de segunda mano comprada. */
public record ShPurchaseItemResponseDTO(
        Long productId,
        String productName,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal subtotal,
        BigDecimal discount
) {
}
