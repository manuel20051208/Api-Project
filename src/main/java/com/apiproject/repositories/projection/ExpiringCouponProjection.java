package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

/** Cupon (producto, segunda mano o servicio) que vence pronto, para avisar a su tienda. */
public interface ExpiringCouponProjection {
    Long getAdminId();
    String getCode();
    /** producto | segunda mano | servicio */
    String getKind();
    LocalDateTime getDateLimit();
}
