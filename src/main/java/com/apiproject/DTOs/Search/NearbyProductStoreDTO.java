package com.apiproject.DTOs.Search;

import java.math.BigDecimal;
import java.util.List;

/** Tienda cercana con los productos que coincidieron con la busqueda. */
public record NearbyProductStoreDTO(
        Long adminId,
        String businessName,
        String photo,
        String address,
        String phone,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal distanceKm,
        double relevance,
        double rankScore,
        List<ProductSearchHitDTO> matchedProducts,
        int totalMatches,
        List<String> matchedCategories
) {}
