package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos la tarjeta de segunda mano con dueño e imagen principal sin cargar la entidad completa. */
public interface ShProductCardProjection {
    Long getId();
    String getName();
    BigDecimal getPrice();
    Integer getStock();
    String getCategory();
    String getDescription();
    Boolean getActive();
    LocalDateTime getTimeOfUse();
    Long getLevelOfSecondHandProduct();
    String getOwnerName();
    String getImageUrl();
}
