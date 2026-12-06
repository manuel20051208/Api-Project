package com.apiproject.DTOs.General;

import java.math.BigDecimal;

import com.apiproject.DTOs.Admin.ProductImageDTO;
import com.apiproject.entities.general.Product;

import java.util.List;

/** Devolvemos el producto normal con sus imagenes para mostrarlo en el catalogo. */
public record ProductResponseDTO(
        Long id,
        String name,
        BigDecimal price,
        Integer stock,
        String category,
        String description,
        boolean active,
        Long userAdminId,
        List<ProductImageDTO> images
) {
    // Armamos la respuesta con las imagenes para que el front no reciba la entidad de JPA.
    public static ProductResponseDTO fromEntity(Product product){
        return new ProductResponseDTO(
                product.getId(),
                product.getName(),
                product.getPrice(),
                product.getStock(),
                product.getCategory(),
                product.getDescription(),
                product.isActive(),
                product.getUserAdmin() != null ? product.getUserAdmin().getId() : null,
                product.getImages().stream()
                        .map(ProductImageDTO::fromEntity)
                        .toList()
        );
    }
}