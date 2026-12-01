package com.apiproject.DTOs.Auth;

/** Body de /api/auth/refresh y /api/auth/logout (en logout es opcional). */
public record RefreshRequestDTO(String refreshToken) {
}
