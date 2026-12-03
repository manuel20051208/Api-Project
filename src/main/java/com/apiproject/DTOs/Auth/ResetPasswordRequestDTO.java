package com.apiproject.DTOs.Auth;

/** Body de POST /api/auth/reset-password: el correo, el codigo de 6 digitos que llego y la contrasena nueva. */
public record ResetPasswordRequestDTO(String email, String code, String newPassword) {
    @Override
    public String toString() {
        return "ResetPasswordRequestDTO[email=" + email + "]";
    }
}
