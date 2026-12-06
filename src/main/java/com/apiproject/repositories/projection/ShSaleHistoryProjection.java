package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos el ítem de segunda mano con precio, descuento y estado sin cargar la entidad completa. */
public interface ShSaleHistoryProjection {
    Long getId();
    Long getSaleId();
    Long getProductId();
    String getProductName();
    Integer getQuantity();
    BigDecimal getUnitPrice();
    BigDecimal getSubtotal();
    BigDecimal getDiscount();
    BigDecimal getItemDiscount();
    String getSaleStatus();
    String getCuponCode();
    String getState();
    LocalDateTime getDate();
}
