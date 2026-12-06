package com.apiproject.DTOs.Admin;

import com.apiproject.entities.general.SalesItem;
import com.apiproject.enums.Status;

import java.time.LocalDateTime;

/** Devolvemos el detalle de un producto vendido dentro de una venta. */
public record SaleItemResponseDTO(
        Long id,
        String name,
        String productName,
        Integer quantity,
        Status status,
        LocalDateTime date
) {
    public static SaleItemResponseDTO fromEntity(SalesItem salesItem) {
        return new SaleItemResponseDTO(
                salesItem.getId(),
                salesItem.getUserClient().getFullName(),
                salesItem.getProduct().getName(),
                salesItem.getQuantity(),
                salesItem.getState(),
                salesItem.getDate());
    }
}