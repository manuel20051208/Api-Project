package com.apiproject.DTOs.Auth;

/** Recibimos las credenciales con las que el cliente inicia sesion. */
public record LoginClientRequestDTO(
        String email,
        String password) {
}
