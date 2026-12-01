package com.apiproject.repositories.projection;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Fila de "mis favoritos": datos del producto + su primera imagen + cuando se marco. */
public interface ProductFavoriteProjection {
    Long getProductId();
    String getName();
    BigDecimal getPrice();
    String getCategory();
    Integer getStock();
    Boolean getActive();
    Long getStoreId();
    String getImageUrl();
    LocalDateTime getAddedAt();
}
