package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos el cupón y sus productos ya agrupados sin cargar la entidad completa. */
public interface CuponAdminProjection {
    Long getId();
    String getCuponCode();
    LocalDateTime getCuponDateLimit();
    BigDecimal getDiscount();
    Integer getQuantity();
    LocalDateTime getStartDate();
    Boolean getAppliesToAll();
    Long getOwnerId();
    String getAppliedProducts();
    String getAppliedProductIds();
}
