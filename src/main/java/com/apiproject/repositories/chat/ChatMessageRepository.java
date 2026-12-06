package com.apiproject.repositories.chat;

import com.apiproject.entities.chat.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** Traemos mensajes por tramos y marcamos los del otro participante como leídos. */
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    /** Los mas nuevos primero; beforeId pagina hacia atras (null = desde el ultimo). */
    @Query(value = """
            SELECT * FROM chat_messages
            WHERE conversation_id = :conversationId AND (CAST(:beforeId AS BIGINT) IS NULL OR id < :beforeId)
            ORDER BY id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<ChatMessage> findLatest(@Param("conversationId") Long conversationId, @Param("beforeId") Long beforeId,
                                 @Param("limit") int limit);

    /** Los posteriores a afterId, en orden (ponerse al dia tras reconectar el SSE). */
    @Query(value = """
            SELECT * FROM chat_messages
            WHERE conversation_id = :conversationId AND id > :afterId
            ORDER BY id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<ChatMessage> findAfter(@Param("conversationId") Long conversationId, @Param("afterId") Long afterId,
                                @Param("limit") int limit);

    /** Marca como leidos los mensajes que escribio la otra parte. */
    @Modifying
    @Query(value = """
            UPDATE chat_messages SET read_at = :now
            WHERE conversation_id = :conversationId AND sender_role <> :readerRole AND read_at IS NULL
            """, nativeQuery = true)
    int markRead(@Param("conversationId") Long conversationId, @Param("readerRole") String readerRole,
                 @Param("now") LocalDateTime now);

    /** No leidos de todas mis conversaciones (badge). */
    @Query(value = """
            SELECT COUNT(*) FROM chat_messages m
            JOIN chat_conversations c ON c.id = m.conversation_id
            WHERE m.read_at IS NULL AND m.sender_role <> :myRole
              AND ((:myRole = 'ADMIN' AND c.admin_id = :myId) OR (:myRole = 'CLIENT' AND c.client_id = :myId))
            """, nativeQuery = true)
    long countUnread(@Param("myRole") String myRole, @Param("myId") Long myId);
}
