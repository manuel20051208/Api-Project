package com.apiproject.DTOs.General;

import java.util.List;

/** Recibimos el carrito de segunda mano y el codigo de cupon opcional. */
public record ShPurchaseRequestDTO(
        Long clientId,
        String cuponCode,
        List<ShPurchaseItemRequestDTO> items
) {
}
