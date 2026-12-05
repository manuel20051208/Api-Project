package com.apiproject.events;

import com.apiproject.DTOs.Chat.ChatStreamEvents;
import com.apiproject.entities.chat.ChatMessage;
import com.apiproject.services.admin.NotificationStreamHub;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Entrega en vivo del chat (V30) por /api/chat/stream: MESSAGE (a las dos partes, asi quien envia lo ve
 * en sus otras pestanas), READ y TYPING (solo a la otra parte). Despues del commit y sin relanzar: si el
 * SSE falla, el mensaje ya quedo guardado. El hub vive en memoria (una instancia del backend); si se
 * escalara a varias, aqui iria un pub/sub (Postgres LISTEN/NOTIFY, Redis o Kafka).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatEventListener {

    private final NotificationStreamHub hub;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMessage(AppEvents.ChatMessageSent event) {
        try {
            ChatStreamEvents.Message data = ChatStreamEvents.Message.of(event.message());
            hub.pushChat(true, event.adminId(), ChatStreamEvents.MESSAGE, data);
            hub.pushChat(false, event.clientId(), ChatStreamEvents.MESSAGE, data);
        } catch (RuntimeException ex) {
            log.error("No se pudo entregar por SSE el mensaje {}", event.message().id(), ex);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRead(AppEvents.ChatRead event) {
        try {
            toOtherParty(event.readerRole(), event.clientId(), event.adminId(), ChatStreamEvents.READ,
                    new ChatStreamEvents.Read(ChatStreamEvents.READ, event.conversationId(), event.readerRole(),
                            event.readAt()));
        } catch (RuntimeException ex) {
            log.error("No se pudo avisar la lectura del chat {}", event.conversationId(), ex);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTyping(AppEvents.ChatTyping event) {
        try {
            toOtherParty(event.senderRole(), event.clientId(), event.adminId(), ChatStreamEvents.TYPING,
                    new ChatStreamEvents.Typing(ChatStreamEvents.TYPING, event.conversationId(), event.senderRole()));
        } catch (RuntimeException ex) {
            log.debug("No se pudo avisar TYPING del chat {}", event.conversationId(), ex);
        }
    }

    private void toOtherParty(String fromRole, Long clientId, Long adminId, String name, Object data) {
        if (ChatMessage.ADMIN.equals(fromRole)) {
            hub.pushChat(false, clientId, name, data);
        } else {
            hub.pushChat(true, adminId, name, data);
        }
    }
}
