package com.apiproject.DTOs.Auth;

/** Body de POST /api/auth/verify-email: el correo y el codigo de 6 digitos que llego. */
public record VerifyEmailRequestDTO(String email, String code) {
}
