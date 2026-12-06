package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDate;

/** Recibimos el ítem vendido con cliente, producto y tipo de venta sin cargar la entidad completa. */
public interface SaleItemViewProjection {
    Long getId();
    Long getUserId();
    String getClientName();
    String getProductName();
    Integer getQuantity();
    BigDecimal getTotalCalculated();
    String getState();
    LocalDate getDate();
    /** NEW | SECOND_HAND: el id sale de sale_items o de sh_sales_item (pueden repetirse). */
    String getSaleType();
}
