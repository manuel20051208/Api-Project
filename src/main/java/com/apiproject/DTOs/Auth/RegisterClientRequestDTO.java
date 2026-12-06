package com.apiproject.DTOs.Auth;

import java.time.LocalDateTime;

/** Recibimos los datos para registrar un cliente nuevo. */
public record RegisterClientRequestDTO(
        String username,
        String fullName,
        String email,
        String password,
        Long phone,
        String address,
        LocalDateTime createdAt
) {
}
