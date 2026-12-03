package com.apiproject.DTOs.Search;

import java.util.List;

/**
 * Respuesta de GET /api/search/products.
 *
 * @param mode HYBRID (semantica + texto) o TEXT (sin pgvector o sin proveedor de embeddings)
 */
public record ProductSearchResponseDTO(String query, String mode, List<ProductSearchHitDTO> results) {
    public static final String HYBRID = "HYBRID";
    public static final String TEXT = "TEXT";
}
