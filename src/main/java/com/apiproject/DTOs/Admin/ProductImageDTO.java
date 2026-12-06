package com.apiproject.DTOs.Admin;

import com.apiproject.entities.admin.ProductImage;

/** Devolvemos la imagen de un producto con su URL y el orden para el catalogo. */
public record ProductImageDTO(
        Long id,
        String fileName,
        Long displayOrder,
        String url) {

    public static ProductImageDTO fromEntity(ProductImage productImage) {
        return new ProductImageDTO(
                productImage.getId(),
                productImage.getFileName(),
                productImage.getDisplayOrder(),
                productImage.getUrl());
    }
}
