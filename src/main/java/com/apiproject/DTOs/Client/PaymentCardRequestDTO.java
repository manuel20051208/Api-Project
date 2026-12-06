package com.apiproject.DTOs.Client;

/** Recibimos los datos visibles de una tarjeta para guardarla en la cuenta del cliente. */
public record PaymentCardRequestDTO(
        String cardHolderName,
        String brand,
        String lastFour,
        Boolean active
) {
}
