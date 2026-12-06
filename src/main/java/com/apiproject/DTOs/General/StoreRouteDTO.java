package com.apiproject.DTOs.General;

import com.apiproject.DTOs.support.GoogleMapsLinks;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * GET /api/stores/{adminId}/route: ruta por calles del cliente hasta UNA tienda, lista para dibujar.
 * distanceKm (2 decimales) y durationMin (1 decimal) son por calles; straightLineKm es la linea recta.
 * geometry es un GeoJSON LineString: coordinates en orden [lng, lat] (Leaflet necesita [lat, lng]:
 * invertir; Mapbox/MapLibre/OpenLayers lo usan tal cual).
 */
public record StoreRouteDTO(
        Long adminId,
        String businessName,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String mode,
        BigDecimal distanceKm,
        BigDecimal durationMin,
        BigDecimal straightLineKm,
        Geometry geometry
) {
    /** La misma ruta abierta en Google Maps, con el modo pedido (driving|walking|cycling). */
    @JsonProperty("googleMapsUrl")
    public String googleMapsUrl() {
        return GoogleMapsLinks.directions(latitude, longitude, mode);
    }

    /** GeoJSON LineString. */
    public record Geometry(String type, List<double[]> coordinates) {
        // Convertimos las coordenadas de la ruta a la geometria que entiende el mapa.
        public static Geometry lineString(List<double[]> coordinates) {
            return new Geometry("LineString", coordinates);
        }
    }
}
