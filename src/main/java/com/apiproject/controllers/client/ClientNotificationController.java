package com.apiproject.controllers.client;

import com.apiproject.DTOs.Client.ClientNotificationResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.NotificationStreamHub;
import com.apiproject.services.client.ClientNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * Notificaciones del cliente: compra confirmada, cupon asignado, venta cancelada y avisos de
 * contrataciones. Mismo esquema que las del admin: SSE en vivo mas historial. Solo CLIENT.
 */
@Tag(name = "Client notifications", description = "Notificaciones del cliente: compra confirmada, cupon asignado, venta cancelada por la tienda")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/client-notification")
public class ClientNotificationController {

    private final ClientNotificationService service;
    private final NotificationStreamHub hub;

    @Operation(summary = "Stream SSE en vivo. Evento: name = tipo, data = {id, clientId, tipo, mensaje, leida, timestamp}")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal AuthenticatedUser client, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform"); // sin no-transform el proxy de Next comprime y acumula
        response.setHeader("X-Accel-Buffering", "no"); // que nginx no acumule los eventos
        return hub.registerClient(client.id());
    }

    @Operation(summary = "Historial: las mas nuevas primero (beforeId pagina hacia atras) o, con sinceId, las posteriores a ese id")
    @GetMapping
    public List<ClientNotificationResponseDTO> list(
            @AuthenticationPrincipal AuthenticatedUser client,
            @RequestParam(required = false) Long sinceId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "50") int limit) {
        return service.list(client.id(), sinceId, beforeId, limit);
    }

    @Operation(summary = "Cantidad de no leidas")
    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal AuthenticatedUser client) {
        return Map.of("unread", service.unreadCount(client.id()));
    }

    @Operation(summary = "Marca una como leida (idempotente; 404 si no es tuya)")
    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser client) {
        service.markRead(id, client.id());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Marca todas como leidas")
    @PatchMapping("/read-all")
    public Map<String, Integer> markAllRead(@AuthenticationPrincipal AuthenticatedUser client) {
        return Map.of("updated", service.markAllRead(client.id()));
    }
}
