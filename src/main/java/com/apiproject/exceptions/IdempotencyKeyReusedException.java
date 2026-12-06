package com.apiproject.exceptions;

/**
 * Se reuso un Idempotency-Key con un carrito distinto al de la compra original. No se repite
 * la compra ni se devuelve la anterior: el GlobalExceptionHandler responde 422.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException() {
        super("El Idempotency-Key ya se uso con una compra distinta. Genera una llave nueva para esta compra.");
    }
}
