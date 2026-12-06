package com.apiproject.repositories.projection;

import java.math.BigDecimal;

/** Recibimos la tienda cercana con ubicación y distancia sin cargar la entidad completa. */
public interface NearbyStoreProjection {
    Long getAdminId();
    String getBusinessName();
    String getPhoto();
    String getAddress();
    BigDecimal getLatitude();
    BigDecimal getLongitude();
    Double getDistanceKm();
    Long getActiveProducts();
}
