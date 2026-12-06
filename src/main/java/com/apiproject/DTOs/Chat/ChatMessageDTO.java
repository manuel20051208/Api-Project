package com.apiproject.DTOs.Chat;

import com.apiproject.entities.chat.ChatConversation;
import com.apiproject.entities.chat.ChatMessage;

import java.time.LocalDateTime;

/** senderRole: CLIENT | ADMIN; senderId = id en clients o en users segun el rol. readAt null = sin leer. */
public record ChatMessageDTO(
        Long id,
        Long conversationId,
        String senderRole,
        Long senderId,
        String body,
        LocalDateTime createdAt,
        LocalDateTime readAt
) {
    // Convertimos el mensaje guardado al formato que reciben ambos lados del chat.
    public static ChatMessageDTO from(ChatMessage m, ChatConversation c) {
        Long senderId = ChatMessage.ADMIN.equals(m.getSenderRole()) ? c.getAdminId() : c.getClientId();
        return new ChatMessageDTO(m.getId(), m.getConversationId(), m.getSenderRole(), senderId, m.getBody(),
                m.getCreatedAt(), m.getReadAt());
    }
}
