package com.apiproject.exceptions;

/** El header Idempotency-Key llego vacio o con un formato no permitido: 400. */
public class InvalidIdempotencyKeyException extends RuntimeException {

    public InvalidIdempotencyKeyException(String message) {
        super(message);
    }
}
