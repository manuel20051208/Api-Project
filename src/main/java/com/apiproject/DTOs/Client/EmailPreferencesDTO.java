package com.apiproject.DTOs.Client;

/**
 * V31: preferencias de correo de la cuenta del token (GET/PUT /api/email-preferences).
 * CLIENT usa los 4; ADMIN solo {@code hires} (solicitud de trabajo nueva) y recibe los otros en null.
 * En el PUT un campo null = no cambiar. Verificar correo y restablecer contrasena siempre se envian.
 */
public record EmailPreferencesDTO(
        Boolean purchases,
        Boolean coupons,
        Boolean cancellations,
        Boolean hires
) {}
