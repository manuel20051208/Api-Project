package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos cada compra del cliente con descuentos y estado sin cargar la entidad completa. */
public interface ClientHistoryProjection {
    Long getSaleItemId();
    Long getClientId();
    String getClientName();
    String getClientEmail();
    Long getSaleId();
    Long getUserId();
    Long getProductId();
    String getProductName();
    String getProductCategory();
    Integer getQuantity();
    BigDecimal getUnitPrice();
    BigDecimal getSubtotal();
    BigDecimal getTotalAmount();
    BigDecimal getDiscount();
    BigDecimal getItemDiscount();
    String getSaleStatus();
    String getCuponCode();
    String getState();
    LocalDateTime getOccurredAt();
    /** NEW | SECOND_HAND: indica si saleId es de /api/sale o de /api/sh-sale. */
    String getSaleType();
}