package com.apiproject.exceptions;

import java.time.LocalDateTime;

/**
 * Forma comun de los errores que devuelve la API (siempre JSON).
 * Asi el front puede leer status, message y path sin tener que adivinar el formato de cada fallo.
 */
public record ApiError(
        LocalDateTime timestamp,
        int status,
        String error,
        String message,
        String path
) {
}