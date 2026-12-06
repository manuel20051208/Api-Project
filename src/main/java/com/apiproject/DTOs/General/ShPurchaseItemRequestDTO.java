package com.apiproject.DTOs.General;

/** Recibimos el producto y cantidad de una linea del carrito de segunda mano. */
public record ShPurchaseItemRequestDTO(
        Long productId,
        Integer quantity
) {
}
