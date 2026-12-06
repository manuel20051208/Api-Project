package com.apiproject.controllers.chat;

import com.apiproject.DTOs.Chat.ChatConversationDTO;
import com.apiproject.DTOs.Chat.ChatMessageDTO;
import com.apiproject.DTOs.Chat.ChatMessageRequestDTO;
import com.apiproject.DTOs.Chat.StartConversationRequestDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.chat.ChatService;
import com.apiproject.services.chat.ChatService.Party;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.apiproject.services.admin.NotificationStreamHub;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * Chat entre cliente y tienda. El cliente abre la conversacion; despues las dos partes leen y
 * escriben. Los mensajes se guardan en Postgres y se entregan en vivo por SSE (/stream).
 */
@Tag(name = "Chat", description = "Chat cliente <-> tienda (V30). En vivo por GET /api/chat/stream: MESSAGE, READ, TYPING")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService service;
    private final NotificationStreamHub hub;

    @Operation(summary = "Stream SSE. Eventos (data con type igual): MESSAGE = MessageDTO (tambien al que envia), "
            + "READ = {conversationId, readerRole, readAt}, TYPING = {conversationId, senderRole}; ': ping' cada 25 s")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal AuthenticatedUser user, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform"); // sin no-transform el proxy de Next acumula
        response.setHeader("X-Accel-Buffering", "no");
        return hub.registerChat(user.isAdmin(), user.id());
    }

    @Operation(summary = "CLIENT: abre (o recupera) el chat con una tienda; productId opcional (de esa tienda), message opcional")
    @PostMapping("/conversations")
    public ChatConversationDTO start(@AuthenticationPrincipal AuthenticatedUser client,
                                     @Valid @RequestBody StartConversationRequestDTO request) {
        return service.start(client.id(), request.adminId(), request.productId(), request.message());
    }

    @Operation(summary = "Bandeja de chats (actividad mas reciente primero), con no leidos por conversacion")
    @GetMapping("/conversations")
    public List<ChatConversationDTO> inbox(@AuthenticationPrincipal AuthenticatedUser user,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "30") int size) {
        return service.inbox(party(user), page, size);
    }

    @Operation(summary = "Una conversacion (404 si no es tuya)")
    @GetMapping("/conversations/{id}")
    public ChatConversationDTO get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        return service.get(party(user), id);
    }

    @Operation(summary = "Mensajes: los mas nuevos primero (beforeId pagina hacia atras) o, con afterId, los posteriores en orden")
    @GetMapping("/conversations/{id}/messages")
    public List<ChatMessageDTO> messages(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id,
                                         @RequestParam(required = false) Long beforeId,
                                         @RequestParam(required = false) Long afterId,
                                         @RequestParam(defaultValue = "50") int limit) {
        return service.messages(party(user), id, beforeId, afterId, limit);
    }

    @Operation(summary = "Envia un mensaje (max 2000 caracteres)")
    @PostMapping("/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageDTO send(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id,
                               @Valid @RequestBody ChatMessageRequestDTO request) {
        return service.send(party(user), id, request.body());
    }

    @Operation(summary = "Marca como leidos los mensajes de la otra parte (204; le llega READ)")
    @PatchMapping("/conversations/{id}/read")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        service.markRead(party(user), id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Esta escribiendo (204; le llega TYPING a la otra parte, no se guarda)")
    @PostMapping("/conversations/{id}/typing")
    public ResponseEntity<Void> typing(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        service.typing(party(user), id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Total de mensajes sin leer (badge)")
    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal AuthenticatedUser user) {
        return Map.of("unread", service.unreadCount(party(user)));
    }

    // Arma el "quien pregunta" para el service: id y si es admin. Asi el chat valida que sea parte.
    private static Party party(AuthenticatedUser user) {
        return new Party(user.id(), user.isAdmin());
    }
}
