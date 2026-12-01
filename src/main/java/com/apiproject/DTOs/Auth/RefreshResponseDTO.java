package com.apiproject.DTOs.Auth;

/** Respuesta de POST /api/auth/refresh: access token nuevo + refresh token rotado. */
public record RefreshResponseDTO(
        String token,
        String refreshToken,
        String accountType,
        long expiresInMs
) {
}
