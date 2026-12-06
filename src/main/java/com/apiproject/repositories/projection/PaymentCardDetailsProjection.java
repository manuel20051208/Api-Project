package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

/** Recibimos los datos visibles de una tarjeta sin cargar la entidad completa. */
public interface PaymentCardDetailsProjection {
    Long getId();
    Long getClientId();
    String getCardHolderName();
    String getBrand();
    String getLastFour();
    boolean isActive();
    LocalDateTime getCreatedAt();
}
