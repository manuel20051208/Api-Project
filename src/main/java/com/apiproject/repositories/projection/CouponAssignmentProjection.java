package com.apiproject.repositories.projection;

/** Recibimos la asignación del cupón con límite y usos sin cargar la entidad completa. */
public interface CouponAssignmentProjection {
    Long getId();
    String getClientName();
    String getClientEmail();
    Integer getUsageLimit();
    Long getUsedCount();
    String getProductName();
}