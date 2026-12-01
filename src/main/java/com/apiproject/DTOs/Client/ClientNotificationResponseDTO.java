package com.apiproject.DTOs.Client;

import com.apiproject.entities.client.ClientNotification;

import java.time.LocalDateTime;

/** Mismo formato que la notificacion del admin, con clientId en vez de adminId. */
public record ClientNotificationResponseDTO(
        Long id,
        Long clientId,
        String tipo,
        String mensaje,
        boolean leida,
        LocalDateTime timestamp
) {
    public static ClientNotificationResponseDTO fromEntity(ClientNotification n) {
        return new ClientNotificationResponseDTO(n.getId(), n.getClientId(), n.getType(), n.getMessage(),
                n.getReadAt() != null, n.getCreatedAt());
    }
}
