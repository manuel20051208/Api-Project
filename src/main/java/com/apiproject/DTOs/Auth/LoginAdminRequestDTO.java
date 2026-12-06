package com.apiproject.DTOs.Auth;

/** Recibimos las credenciales con las que el admin inicia sesion. */
public record LoginAdminRequestDTO(
        String email,
        String password) {
}
