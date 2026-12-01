package com.apiproject.repositories.projection;

import java.math.BigDecimal;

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
