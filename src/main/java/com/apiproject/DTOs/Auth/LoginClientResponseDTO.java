package com.apiproject.DTOs.Auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.apiproject.entities.client.UserClient;
import com.apiproject.enums.ColorTypes;

import java.time.LocalDateTime;

/** Devolvemos los datos y tokens de la sesion del cliente, o su registro pendiente de verificar. */
public record LoginClientResponseDTO(
        Long id,
        String fullName,
        String email,
        Number phone,
        String address,
        LocalDateTime createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String photo,
        ColorTypes colorTypes,
        String accountType,
        String token,
        String message,
        // Para renovar la sesion en POST /api/auth/refresh
        String refreshToken
) {
    // Armamos la sesion con los tokens despues de autenticar al cliente.
    public static LoginClientResponseDTO fromClient(UserClient userClient, String token, String refreshToken) {
        return new LoginClientResponseDTO(
                userClient.getId(),
                userClient.getFullName(),
                userClient.getEmail(),
                userClient.getPhone(),
                userClient.getAddress(),
                userClient.getCreatedAt(),
                userClient.getPhoto(),
                userClient.getColorTypes(),
                "CLIENT",
                token,
                "Inicio de sesion exitoso",
                refreshToken);
    }

    /** Registro: cuenta creada sin sesion (falta verificar el correo). */
    public static LoginClientResponseDTO pendingVerification(UserClient userClient) {
        LoginClientResponseDTO base = fromClient(userClient, null, null);
        return new LoginClientResponseDTO(base.id(), base.fullName(), base.email(), base.phone(), base.address(),
                base.createdAt(), base.photo(), base.colorTypes(), base.accountType(), null,
                "Cuenta creada. Te enviamos un correo para verificarla antes de iniciar sesion.", null);
    }
}
