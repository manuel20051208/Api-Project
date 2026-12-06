package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos el cupón normal asignado con cliente y producto sin cargar la entidad completa. */
public interface ProductCuponAssignmentProjection {
    Long getId();
    Long getClientId();
    String getClientName();
    String getClientEmail();
    Long getCuponId();
    String getCuponCode();
    BigDecimal getDiscount();
    LocalDateTime getCuponDateLimit();
    Long getProductId();
    String getProductName();
    Integer getUsageLimit();
}