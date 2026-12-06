package com.apiproject.repositories.chat;

import com.apiproject.entities.chat.ChatConversation;
import com.apiproject.repositories.projection.ChatConversationProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** Traemos las conversaciones con su último mensaje y los no leídos. */
public interface ChatConversationRepository extends JpaRepository<ChatConversation, Long> {

    Optional<ChatConversation> findByClientIdAndAdminId(Long clientId, Long adminId);

    /** Ultimo mensaje con LATERAL (usa idx_chat_messages_conversation); no leidos = de la otra parte sin read_at. */
    String SELECT_ROWS = """
            SELECT c.id, c.client_id AS clientId, cl.full_name AS clientName, cl.photo AS clientPhoto,
                   c.admin_id AS adminId, COALESCE(NULLIF(u.business_name, ''), u.full_name) AS businessName,
                   u.profile_photo_url AS adminPhoto, c.product_id AS productId, p.name AS productName,
                   last.body AS lastBody, last.sender_role AS lastSenderRole, last.created_at AS lastCreatedAt,
                   (SELECT COUNT(*) FROM chat_messages m
                     WHERE m.conversation_id = c.id AND m.read_at IS NULL AND m.sender_role <> :myRole) AS unreadCount,
                   COALESCE(c.last_message_at, c.created_at) AS updatedAt
            FROM chat_conversations c
            JOIN clients cl ON cl.id = c.client_id
            JOIN users u ON u.id = c.admin_id
            LEFT JOIN products p ON p.id = c.product_id
            LEFT JOIN LATERAL (
                SELECT m.body, m.sender_role, m.created_at FROM chat_messages m
                WHERE m.conversation_id = c.id ORDER BY m.id DESC LIMIT 1
            ) last ON TRUE
            """;

    /** Bandeja: la de actividad mas reciente primero. */
    @Query(value = SELECT_ROWS + """
            WHERE (:myRole = 'ADMIN' AND c.admin_id = :myId) OR (:myRole = 'CLIENT' AND c.client_id = :myId)
            ORDER BY COALESCE(c.last_message_at, c.created_at) DESC, c.id DESC
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<ChatConversationProjection> findInbox(@Param("myRole") String myRole, @Param("myId") Long myId,
                                               @Param("limit") int limit, @Param("offset") int offset);

    @Query(value = SELECT_ROWS + " WHERE c.id = :id", nativeQuery = true)
    Optional<ChatConversationProjection> findRow(@Param("id") Long id, @Param("myRole") String myRole);
}
