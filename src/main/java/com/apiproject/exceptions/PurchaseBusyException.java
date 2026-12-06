package com.apiproject.exceptions;

/**
 * La compra no consiguio el bloqueo del stock a tiempo (lock_timeout o deadlock) porque hay
 * otras compras sobre los mismos productos. El GlobalExceptionHandler la traduce a un 503 con
 * el header Retry-After, para que el front reintente en vez de quedarse congelado.
 */
public class PurchaseBusyException extends RuntimeException {

    private final int retryAfterSeconds;

    public PurchaseBusyException(int retryAfterSeconds, Throwable cause) {
        super("Estamos procesando demasiadas compras en este momento. Intenta nuevamente en "
                + retryAfterSeconds + " segundos.", cause);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
