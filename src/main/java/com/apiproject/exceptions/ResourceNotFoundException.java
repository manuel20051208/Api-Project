package com.apiproject.exceptions;

/**
 * Excepcion para cuando lo que se busca no existe (producto, cliente, venta...).
 * El GlobalExceptionHandler la traduce a un 404 con el mensaje que le pasemos.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}