package com.apiproject.DTOs.General;

import java.math.BigDecimal;

/** Devolvemos el producto, precio y subtotal de una linea comprada. */
public record PurchaseItemResponseDTO(
        Long productId,
        String productName,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal subtotal,
        BigDecimal discount
) {
}
