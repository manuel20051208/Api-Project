package com.apiproject.entities.chat;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Conversacion entre un cliente y una tienda (admin). Una sola por par (V30). */
@NoArgsConstructor
@Data
@Entity
@Table(name = "chat_conversations")
public class ChatConversation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false)
    private Long clientId;

    @Column(name = "admin_id", nullable = false)
    private Long adminId;

    /** Producto por el que pregunto el cliente (opcional; el ultimo con el que abrio el chat). */
    @Column(name = "product_id")
    private Long productId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_message_at")
    private LocalDateTime lastMessageAt;

    public ChatConversation(Long clientId, Long adminId) {
        this.clientId = clientId;
        this.adminId = adminId;
        this.createdAt = LocalDateTime.now();
    }
}
