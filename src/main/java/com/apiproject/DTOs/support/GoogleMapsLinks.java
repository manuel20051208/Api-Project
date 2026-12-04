package com.apiproject.DTOs.support;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Enlace "Como llegar" de Google Maps (URL publica, sin API key). No reemplaza el mapa propio: solo abre
 * la navegacion de Google (app en el celular, web en el PC) con la tienda como destino.
 * Sin origen a proposito: Google usa la ubicacion actual del dispositivo, que es la buena para navegar.
 */
public final class GoogleMapsLinks {
    private static final String BASE = "https://www.google.com/maps/dir/?api=1&destination=";

    private GoogleMapsLinks() {}

    /** mode de la API (driving|walking|cycling, null = driving) a travelmode de Google. */
    public static String directions(BigDecimal latitude, BigDecimal longitude, String mode) {
        if (latitude == null || longitude == null) return null;
        String travelMode = switch (mode == null ? "driving" : mode.toLowerCase(Locale.ROOT)) {
            case "walking" -> "walking";
            case "cycling" -> "bicycling";
            default -> "driving";
        };
        return BASE + latitude.toPlainString() + "," + longitude.toPlainString() + "&travelmode=" + travelMode;
    }
}
