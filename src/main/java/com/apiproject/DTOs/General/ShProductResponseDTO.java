package com.apiproject.DTOs.General;

import java.math.BigDecimal;

import com.apiproject.DTOs.Admin.ShProductImageDTO;
import com.apiproject.entities.general.SecondHandProduct;

import java.time.LocalDateTime;
import java.util.List;

/** Devolvemos el detalle de un producto de segunda mano con sus imagenes. */
public record ShProductResponseDTO(
        Long id,
        String name,
        BigDecimal price,
        Integer stock,
        String category,
        String description,
        boolean active,
        LocalDateTime timeOfUse,
        Long levelOfSecondHandProduct,
        Long userAdminId,
        List<ShProductImageDTO> images
) {
    // Armamos la respuesta con las imagenes sin devolver la entidad de JPA.
    public static ShProductResponseDTO fromEntity(SecondHandProduct product) {
        return new ShProductResponseDTO(
                product.getId(),
                product.getName(),
                product.getPrice(),
                product.getStock(),
                product.getCategory(),
                product.getDescription(),
                product.isActive(),
                product.getTimeOfUse(),
                product.getLevelOfSecondHandProduct(),
                product.getUserAdmin() != null ? product.getUserAdmin().getId() : null,
                product.getImages().stream()
                        .map(ShProductImageDTO::fromEntity)
                        .toList()
        );
    }
}
