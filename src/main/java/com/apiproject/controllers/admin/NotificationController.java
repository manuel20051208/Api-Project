package com.apiproject.controllers.admin;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.NotificationService;
import com.apiproject.services.admin.NotificationStreamHub;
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
 * Notificaciones del admin (venta nueva, stock bajo, cliente nuevo) por SSE y con historial.
 * El id del admin sale del token, asi que cada uno solo ve las suyas. Solo ADMIN.
 */
@Tag(name = "Notifications", description = "Notificaciones del admin: venta nueva, stock bajo, cliente nuevo")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/notification")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationStreamHub notificationStreamHub;

    @Operation(summary = "Stream SSE en vivo. Evento: name = tipo, data = {id, adminId, tipo, mensaje, leida, timestamp}")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal AuthenticatedUser admin, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform"); // sin no-transform el proxy de Next comprime y acumula
        response.setHeader("X-Accel-Buffering", "no"); // que nginx no acumule los eventos
        return notificationStreamHub.register(admin.id());
    }

    @Operation(summary = "Historial: las mas nuevas primero (beforeId pagina hacia atras) o, con sinceId, las posteriores a ese id")
    @GetMapping
    public List<NotificationResponseDTO> list(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @RequestParam(required = false) Long sinceId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "50") int limit) {
        return notificationService.list(admin.id(), sinceId, beforeId, limit);
    }

    @Operation(summary = "Cantidad de no leidas")
    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal AuthenticatedUser admin) {
        return Map.of("unread", notificationService.unreadCount(admin.id()));
    }

    @Operation(summary = "Marca una como leida (idempotente; 404 si no es tuya)")
    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser admin) {
        notificationService.markRead(id, admin.id());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Marca todas como leidas")
    @PatchMapping("/read-all")
    public Map<String, Integer> markAllRead(@AuthenticationPrincipal AuthenticatedUser admin) {
        return Map.of("updated", notificationService.markAllRead(admin.id()));
    }
}
