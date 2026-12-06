package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos el cupón asignado con servicio y cliente sin cargar la entidad completa. */
public interface ServiceCuponAssignmentProjection {
    Long getId();
    Long getClientId();
    String getClientName();
    String getClientEmail();
    Long getServiceCuponId();
    String getServiceCuponCode();
    BigDecimal getDiscount();
    LocalDateTime getCuponDateLimit();
    Long getServiceId();
    String getServiceName();
    Integer getUsageLimit();
}