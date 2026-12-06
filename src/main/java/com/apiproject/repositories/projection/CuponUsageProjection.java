package com.apiproject.repositories.projection;

import java.math.BigDecimal;

/** Recibimos el id y descuento de un cupón válido sin cargar la entidad completa. */
public interface CuponUsageProjection {
    Long getCuponId();
    BigDecimal getDiscount();
}
