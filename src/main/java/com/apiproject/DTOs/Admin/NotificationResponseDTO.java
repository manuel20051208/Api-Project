package com.apiproject.DTOs.Admin;

import com.apiproject.entities.admin.Notification;

import java.time.LocalDateTime;

/** Mismos nombres que la interfaz Notification del front (hooks/use-notifications.ts) + adminId. */
public record NotificationResponseDTO(
        Long id,
        Long adminId,
        String tipo,
        String mensaje,
        boolean leida,
        LocalDateTime timestamp
) {
    public static NotificationResponseDTO fromEntity(Notification n) {
        return new NotificationResponseDTO(n.getId(), n.getAdminId(), n.getType(), n.getMessage(),
                n.getReadAt() != null, n.getCreatedAt());
    }
}
