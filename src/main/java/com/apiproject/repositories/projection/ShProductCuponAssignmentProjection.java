package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos el cupón de segunda mano con producto y cliente sin cargar la entidad completa. */
public interface ShProductCuponAssignmentProjection {
    Long getId();
    Long getClientId();
    String getClientName();
    String getClientEmail();
    Long getShCuponsId();
    String getShCuponCode();
    BigDecimal getDiscount();
    LocalDateTime getCuponDateLimit();
    Long getShProductId();
    String getProductName();
    Integer getUsageLimit();
}