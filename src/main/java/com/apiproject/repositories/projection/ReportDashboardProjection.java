package com.apiproject.repositories.projection;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/** Recibimos la fila de venta usada en el reporte sin cargar la entidad completa. */
public interface ReportDashboardProjection {

    Long getUserId();

    String getClientName();

    String getProductName();

    Integer getQuantity();

    BigDecimal getTotalCalculated();

    String getState();

    LocalDateTime getDate();

    BigDecimal getCurrentAmount();

    /** NEW | SECOND_HAND */
    String getSaleType();

}