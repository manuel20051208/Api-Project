package com.apiproject.DTOs.Auth;

/** Body de POST /api/auth/reset-password: el token del enlace del correo y la contrasena nueva. */
public record ResetPasswordRequestDTO(String token, String newPassword) {
}
