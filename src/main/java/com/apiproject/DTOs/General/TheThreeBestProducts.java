package com.apiproject.DTOs.General;

/** Devolvemos un producto destacado con el valor que usamos en el ranking. */
public record TheThreeBestProducts(
        Long productId,
        Long userId,
        String name,
        Long amountOfBuys,
        // NEW | SECOND_HAND: productId sale de products o de secondhand_product (pueden repetirse)
        String productType
) {
}
