package com.apiproject.DTOs.Search;

import com.apiproject.DTOs.support.GoogleMapsLinks;
import com.fasterxml.jackson.annotation.JsonProperty;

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
) {
    /** "Como llegar" en Google Maps (en carro); el front lo abre en otra pestana o en la app. */
    @JsonProperty("googleMapsUrl")
    public String googleMapsUrl() {
        return GoogleMapsLinks.directions(latitude, longitude, null);
    }
}
