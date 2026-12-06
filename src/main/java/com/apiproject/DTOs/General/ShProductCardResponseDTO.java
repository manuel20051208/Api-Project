package com.apiproject.DTOs.General;

import java.math.BigDecimal;

import com.apiproject.repositories.projection.ShProductCardProjection;

import java.time.LocalDateTime;

/** Devolvemos la tarjeta de un producto de segunda mano con su primera imagen y vendedor. */
public record ShProductCardResponseDTO(
        Long id,
        String name,
        BigDecimal price,
        Integer stock,
        String category,
        String description,
        boolean active,
        LocalDateTime timeOfUse,
        Long levelOfSecondHandProduct,
        String ownerName,
        String imageUrl
) {
    public static ShProductCardResponseDTO fromProjection(ShProductCardProjection projection) {
        return new ShProductCardResponseDTO(
                projection.getId(),
                projection.getName(),
                projection.getPrice(),
                projection.getStock(),
                projection.getCategory(),
                projection.getDescription(),
                Boolean.TRUE.equals(projection.getActive()),
                projection.getTimeOfUse(),
                projection.getLevelOfSecondHandProduct(),
                projection.getOwnerName(),
                projection.getImageUrl()
        );
    }
}
