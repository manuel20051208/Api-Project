package com.apiproject.entities.chat;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Mensaje de una conversacion. senderRole: CLIENT | ADMIN. */
@NoArgsConstructor
@Data
@Entity
@Table(name = "chat_messages")
public class ChatMessage {
    public static final String CLIENT = "CLIENT";
    public static final String ADMIN = "ADMIN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Column(name = "sender_role", nullable = false, length = 10)
    private String senderRole;

    @Column(nullable = false, length = 2000)
    private String body;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    public ChatMessage(Long conversationId, String senderRole, String body) {
        this.conversationId = conversationId;
        this.senderRole = senderRole;
        this.body = body;
        this.createdAt = LocalDateTime.now();
    }
}
