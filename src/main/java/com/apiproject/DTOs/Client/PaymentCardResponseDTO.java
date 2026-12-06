package com.apiproject.DTOs.Client;

import com.apiproject.entities.client.PaymentCard;
import com.apiproject.repositories.projection.PaymentCardDetailsProjection;

import java.time.LocalDateTime;

/** Devolvemos la tarjeta guardada con sus datos visibles y su estado. */
public record PaymentCardResponseDTO(
        Long id,
        Long clientId,
        String cardHolderName,
        String brand,
        String lastFour,
        boolean active,
        LocalDateTime createdAt
) {
    public static PaymentCardResponseDTO fromEntity(PaymentCard paymentCard) {
        return new PaymentCardResponseDTO(
                paymentCard.getId(),
                paymentCard.getUserClient().getId(),
                paymentCard.getCardHolderName(),
                paymentCard.getBrand(),
                paymentCard.getLastFour(),
                paymentCard.isActive(),
                paymentCard.getCreatedAt()
        );
    }

    // Armamos la tarjeta desde la proyeccion de consulta, sin cargar toda la entidad.
    public static PaymentCardResponseDTO fromProjection(PaymentCardDetailsProjection paymentCard) {
        return new PaymentCardResponseDTO(
                paymentCard.getId(),
                paymentCard.getClientId(),
                paymentCard.getCardHolderName(),
                paymentCard.getBrand(),
                paymentCard.getLastFour(),
                paymentCard.isActive(),
                paymentCard.getCreatedAt()
        );
    }
}
