package com.apiproject.DTOs.General;

import com.apiproject.repositories.projection.ProductFavoriteProjection;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Devolvemos el producto favorito de un cliente para mostrarlo en su lista. */
public record ProductFavoriteResponseDTO(
        Long productId,
        String name,
        BigDecimal price,
        String category,
        Integer stock,
        Boolean active,
        Long storeId,
        String imageUrl,
        LocalDateTime addedAt
) {
    public static ProductFavoriteResponseDTO fromProjection(ProductFavoriteProjection p) {
        return new ProductFavoriteResponseDTO(
                p.getProductId(), p.getName(), p.getPrice(), p.getCategory(), p.getStock(),
                p.getActive(), p.getStoreId(), p.getImageUrl(), p.getAddedAt());
    }
}
