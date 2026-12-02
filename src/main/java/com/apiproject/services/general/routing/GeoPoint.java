package com.apiproject.services.general.routing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Punto WGS84 en grados decimales. Record para que sirva como parte de la key del cache. */
public record GeoPoint(double lat, double lng) {

    /** Redondea a N decimales (4 ~ 11 m): origenes casi iguales comparten cache. */
    public GeoPoint rounded(int decimals) {
        return new GeoPoint(round(lat, decimals), round(lng, decimals));
    }

    /** Formato de OSRM: "lng,lat". */
    String toOsrm() {
        return String.format(Locale.ROOT, "%.6f,%.6f", lng, lat);
    }

    /** Distancia en linea recta (Haversine, radio terrestre 6371 km), igual que la query de /nearby. */
    public double haversineKm(GeoPoint other) {
        double dLat = Math.toRadians(other.lat - lat);
        double dLng = Math.toRadians(other.lng - lng);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(other.lat)) * Math.pow(Math.sin(dLng / 2), 2);
        return 6371.0 * 2 * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    private static double round(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
    }
}
