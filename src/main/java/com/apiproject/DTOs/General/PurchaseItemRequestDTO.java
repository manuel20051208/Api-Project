package com.apiproject.DTOs.General;

/** Recibimos el producto y cantidad de una linea del carrito normal. */
public record PurchaseItemRequestDTO(
        Long productId,
        Integer quantity
) {
}
