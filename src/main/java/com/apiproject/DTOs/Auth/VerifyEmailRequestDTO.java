package com.apiproject.DTOs.Auth;

/** Body de POST /api/auth/verify-email: el ?token= del enlace del correo. */
public record VerifyEmailRequestDTO(String token) {
}
