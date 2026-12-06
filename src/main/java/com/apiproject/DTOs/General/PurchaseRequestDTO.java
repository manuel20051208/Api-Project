package com.apiproject.DTOs.General;

import java.util.List;

/** Recibimos el carrito de compra normal y el codigo de cupon opcional. */
public record PurchaseRequestDTO(
        Long clientId,
        List<Long> userId,
        List<PurchaseItemRequestDTO> items,
        String cuponCode
) {
}