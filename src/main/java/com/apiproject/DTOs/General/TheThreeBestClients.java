package com.apiproject.DTOs.General;

/** Devolvemos un cliente destacado con el valor que usamos en el ranking. */
public record TheThreeBestClients(
        Long clientId,
        Long userId,
        String name,
        Long amountOfBuys
) {
}
