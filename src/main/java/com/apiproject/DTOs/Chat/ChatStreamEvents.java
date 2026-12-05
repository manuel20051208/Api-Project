package com.apiproject.DTOs.Chat;

import java.time.LocalDateTime;

/** Datos de los eventos SSE de /api/chat/stream: cada uno lleva type igual al nombre del evento. */
public final class ChatStreamEvents {

    public static final String MESSAGE = "MESSAGE";
    public static final String READ = "READ";
    public static final String TYPING = "TYPING";

    private ChatStreamEvents() {
    }

    public record Message(String type, Long id, Long conversationId, String senderRole, Long senderId, String body,
                          LocalDateTime createdAt, LocalDateTime readAt) {
        public static Message of(ChatMessageDTO m) {
            return new Message(MESSAGE, m.id(), m.conversationId(), m.senderRole(), m.senderId(), m.body(),
                    m.createdAt(), m.readAt());
        }
    }

    public record Read(String type, Long conversationId, String readerRole, LocalDateTime readAt) {
    }

    public record Typing(String type, Long conversationId, String senderRole) {
    }
}
