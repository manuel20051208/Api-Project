package com.apiproject.services.chat;

import com.apiproject.DTOs.Chat.ChatConversationDTO;
import com.apiproject.DTOs.Chat.ChatMessageDTO;
import com.apiproject.entities.chat.ChatConversation;
import com.apiproject.entities.chat.ChatMessage;
import com.apiproject.events.AppEvents;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.chat.ChatConversationRepository;
import com.apiproject.repositories.chat.ChatMessageRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.general.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Chat cliente <-> tienda (V30). Postgres guarda; la entrega en vivo va por SSE despues del commit
 * ({@code ChatEventListener} -> /api/chat/stream). Quien no es parte de una conversacion recibe 404 (no se revela que existe).
 */
@Service
@RequiredArgsConstructor
public class ChatService {

    public static final int MAX_PAGE = 100;

    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final UserRepository admins;
    private final ClientRepository clients;
    private final ProductRepository products;
    private final ApplicationEventPublisher events;

    /** Quien llama: los ids de clients y users pueden chocar, por eso va siempre con el rol. */
    public record Party(Long id, boolean admin) {
        public String role() {
            return admin ? ChatMessage.ADMIN : ChatMessage.CLIENT;
        }

        boolean owns(ChatConversation c) {
            return admin ? c.getAdminId().equals(id) : c.getClientId().equals(id);
        }
    }

    /**
     * El cliente abre el chat con una tienda (o recupera el que ya tenia). productId, si viene, debe ser
     * de esa tienda y queda como contexto de la conversacion; message, si viene, se envia.
     */
    @Transactional
    public ChatConversationDTO start(Long clientId, Long adminId, Long productId, String firstMessage) {
        if (!admins.existsById(adminId)) throw new ResourceNotFoundException("Tienda no encontrada");
        if (!clients.existsById(clientId)) throw new ResourceNotFoundException("Cliente no encontrado");
        if (productId != null && !products.existsByIdAndUserAdmin_Id(productId, adminId)) {
            throw new ResourceNotFoundException("Producto no encontrado en esa tienda");
        }
        ChatConversation conversation = conversations.findByClientIdAndAdminId(clientId, adminId)
                .orElseGet(() -> new ChatConversation(clientId, adminId));
        if (productId != null) conversation.setProductId(productId);
        conversation = conversations.saveAndFlush(conversation);
        Party client = new Party(clientId, false);
        if (StringUtils.hasText(firstMessage)) {
            append(conversation, client, firstMessage);
        }
        return row(conversation.getId(), client);
    }

    @Transactional(readOnly = true)
    // Traemos las conversaciones de quien llama con paginacion.
    public List<ChatConversationDTO> inbox(Party me, int page, int size) {
        int limit = clamp(size);
        return conversations.findInbox(me.role(), me.id(), limit, Math.max(page, 0) * limit).stream()
                .map(ChatConversationDTO::from).toList();
    }

    @Transactional(readOnly = true)
    // Mostramos el detalle solo si la cuenta pertenece a esta conversacion.
    public ChatConversationDTO get(Party me, Long conversationId) {
        owned(me, conversationId);
        return row(conversationId, me);
    }

    /** Sin afterId: los mas nuevos primero (beforeId pagina hacia atras). Con afterId: los posteriores, en orden. */
    @Transactional(readOnly = true)
    public List<ChatMessageDTO> messages(Party me, Long conversationId, Long beforeId, Long afterId, int limit) {
        ChatConversation conversation = owned(me, conversationId);
        List<ChatMessage> found = afterId != null
                ? messages.findAfter(conversationId, afterId, clamp(limit))
                : messages.findLatest(conversationId, beforeId, clamp(limit));
        return found.stream().map(m -> ChatMessageDTO.from(m, conversation)).toList();
    }

    @Transactional
    // Guardamos el mensaje y publicamos el evento para entregarlo despues del commit.
    public ChatMessageDTO send(Party me, Long conversationId, String body) {
        return append(owned(me, conversationId), me, body);
    }

    /** Marca como leido lo que escribio la otra parte y le avisa (el "visto"). Devuelve cuantos marco. */
    @Transactional
    public int markRead(Party me, Long conversationId) {
        ChatConversation conversation = owned(me, conversationId);
        LocalDateTime now = LocalDateTime.now();
        int updated = messages.markRead(conversationId, me.role(), now);
        if (updated > 0) {
            events.publishEvent(new AppEvents.ChatRead(conversationId, me.role(),
                    conversation.getClientId(), conversation.getAdminId(), now));
        }
        return updated;
    }

    /** "Esta escribiendo": no se guarda, solo se avisa a la otra parte. */
    public void typing(Party me, Long conversationId) {
        ChatConversation conversation = owned(me, conversationId);
        events.publishEvent(new AppEvents.ChatTyping(conversationId, me.role(),
                conversation.getClientId(), conversation.getAdminId()));
    }

    @Transactional(readOnly = true)
    // Contamos los mensajes pendientes de la bandeja actual.
    public long unreadCount(Party me) {
        return messages.countUnread(me.role(), me.id());
    }

    // ================= Helpers =================

    private ChatMessageDTO append(ChatConversation conversation, Party sender, String rawBody) {
        String body = rawBody == null ? "" : rawBody.strip();
        if (body.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "El mensaje esta vacio");
        if (body.length() > 2000) throw new ResponseStatusException(BAD_REQUEST, "Maximo 2000 caracteres");

        ChatMessage saved = messages.save(new ChatMessage(conversation.getId(), sender.role(), body));
        conversation.setLastMessageAt(saved.getCreatedAt());
        conversations.save(conversation);

        ChatMessageDTO dto = ChatMessageDTO.from(saved, conversation);
        events.publishEvent(new AppEvents.ChatMessageSent(dto, conversation.getClientId(), conversation.getAdminId()));
        return dto;
    }

    private ChatConversation owned(Party me, Long conversationId) {
        return conversations.findById(conversationId)
                .filter(me::owns)
                .orElseThrow(() -> new ResourceNotFoundException("Conversacion no encontrada"));
    }

    private ChatConversationDTO row(Long conversationId, Party me) {
        return conversations.findRow(conversationId, me.role()).map(ChatConversationDTO::from)
                .orElseThrow(() -> new ResourceNotFoundException("Conversacion no encontrada"));
    }

    private static int clamp(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE);
    }
}
