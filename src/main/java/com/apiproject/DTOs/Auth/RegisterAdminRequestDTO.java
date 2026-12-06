package com.apiproject.DTOs.Auth;

/** Recibimos los datos para registrar una tienda nueva. */
public record RegisterAdminRequestDTO(
        String password,
        String fullName,
        String email,
        Long phone,
        String businessName) {
}
