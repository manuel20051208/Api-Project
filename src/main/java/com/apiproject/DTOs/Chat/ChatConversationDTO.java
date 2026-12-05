package com.apiproject.DTOs.Chat;

import com.apiproject.repositories.projection.ChatConversationProjection;

import java.time.LocalDateTime;

/**
 * Conversacion vista por una de las partes (contrato del front, docs/mensajeria.md).
 * lastMessage null = aun no hay mensajes; unreadCount = mensajes de la otra parte sin leer.
 */
public record ChatConversationDTO(
        Long id,
        Long clientId,
        String clientName,
        String clientPhoto,
        Long adminId,
        String businessName,
        String adminPhoto,
        Long productId,
        String productName,
        LastMessage lastMessage,
        long unreadCount,
        LocalDateTime updatedAt
) {
    public record LastMessage(String body, String senderRole, LocalDateTime createdAt) {
    }

    public static ChatConversationDTO from(ChatConversationProjection p) {
        LastMessage last = p.getLastBody() == null ? null
                : new LastMessage(p.getLastBody(), p.getLastSenderRole(), p.getLastCreatedAt());
        return new ChatConversationDTO(p.getId(), p.getClientId(), p.getClientName(), p.getClientPhoto(),
                p.getAdminId(), p.getBusinessName(), p.getAdminPhoto(), p.getProductId(), p.getProductName(),
                last, p.getUnreadCount() == null ? 0 : p.getUnreadCount(), p.getUpdatedAt());
    }
}
