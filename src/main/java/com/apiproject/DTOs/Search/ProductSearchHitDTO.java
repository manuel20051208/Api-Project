package com.apiproject.DTOs.Search;

import java.math.BigDecimal;

/**
 * Un producto encontrado por la busqueda (GET /api/search/products y dentro de cada tienda de
 * GET /api/search/nearby).
 * <ul>
 *   <li>productType: NEW (products) o SECOND_HAND (secondhand_product); los ids de las dos tablas chocan.</li>
 *   <li>score: relevancia 0..1 (mas alto = mas parecido). Solo sirve para ordenar, no es una probabilidad.</li>
 *   <li>matchedBy: SEMANTIC (vector), TEXT (palabras) o BOTH.</li>
 * </ul>
 */
public record ProductSearchHitDTO(
        String productType,
        Long productId,
        String name,
        String category,
        String description,
        BigDecimal price,
        Integer stock,
        String imageUrl,
        Long adminId,
        String businessName,
        double score,
        String matchedBy
) {
    public static final String NEW = "NEW";
    public static final String SECOND_HAND = "SECOND_HAND";
}
