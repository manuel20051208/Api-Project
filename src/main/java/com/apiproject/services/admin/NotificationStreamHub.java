package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
import com.apiproject.DTOs.Client.ClientNotificationResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Conexiones SSE abiertas por destinatario (admin o cliente; una por pestaña). Vive en memoria:
 * con una sola instancia del backend alcanza; si se escala a varias, cambiar por pub/sub
 * (Redis/Postgres NOTIFY). Las claves separan admins y clientes porque sus ids son de tablas distintas.
 */
@Slf4j
@Component
public class NotificationStreamHub {

    static final long TIMEOUT_MS = 30 * 60 * 1000L;   // el front reconecta solo al cerrarse
    static final int MAX_CONNECTIONS_PER_ADMIN = 5;    // evita fugas si una pestaña no cierra bien

    private final Map<String, List<SseEmitter>> emittersByRecipient = new ConcurrentHashMap<>();

    // Abre el stream de notificaciones del admin (una conexion por pestaña)
    public SseEmitter register(Long adminId) {
        return registerKey(adminKey(adminId));
    }

    // Lo mismo para el cliente
    public SseEmitter registerClient(Long clientId) {
        return registerKey(clientKey(clientId));
    }

    /** Evento con nombre = tipo y data JSON {id, adminId, tipo, mensaje, leida, timestamp}. */
    public void push(NotificationResponseDTO notification) {
        send(adminKey(notification.adminId()), notification.id(), notification.tipo(), notification);
    }

    /** Evento con nombre = tipo y data JSON {id, clientId, tipo, mensaje, leida, timestamp}. */
    public void pushToClient(ClientNotificationResponseDTO notification) {
        send(clientKey(notification.clientId()), notification.id(), notification.tipo(), notification);
    }

    /** Stream del chat (V30, /api/chat/stream): claves aparte de las notificaciones. */
    public SseEmitter registerChat(boolean admin, Long userId) {
        return registerKey(chatKey(admin, userId));
    }

    /** Evento del chat: name = MESSAGE | READ | TYPING. Sin id SSE (al reconectar el front vuelve a pedir la lista). */
    public void pushChat(boolean admin, Long userId, String name, Object data) {
        send(chatKey(admin, userId), null, name, data);
    }

    /** Latido cada 25 s: mantiene viva la conexion tras proxies y limpia las muertas. */
    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        emittersByRecipient.values().forEach(emitters -> {
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    emitters.remove(emitter);
                }
            }
        });
    }

    int connectionCount(Long adminId) {
        return emittersByRecipient.getOrDefault(adminKey(adminId), List.of()).size();
    }

    int clientConnectionCount(Long clientId) {
        return emittersByRecipient.getOrDefault(clientKey(clientId), List.of()).size();
    }

    // ================= Helpers =================

    // Crea la conexion SSE, la guarda en la lista del destinatario y la quita sola cuando se cierra, vence o falla
    private SseEmitter registerKey(String key) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        List<SseEmitter> emitters = emittersByRecipient.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());
        while (emitters.size() >= MAX_CONNECTIONS_PER_ADMIN) {
            emitters.removeFirst().complete(); // la mas vieja
        }
        emitters.add(emitter);
        Runnable remove = () -> emitters.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        try {
            emitter.send(SseEmitter.event().comment("connected")); // manda los headers ya
        } catch (IOException e) {
            remove.run();
        }
        return emitter;
    }

    // Manda el evento a todas las pestañas abiertas de ese destinatario
    private void send(String key, Long id, String name, Object data) {
        List<SseEmitter> emitters = emittersByRecipient.getOrDefault(key, List.of());
        for (SseEmitter emitter : emitters) {
            try {
                SseEmitter.SseEventBuilder event = SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON);
                if (id != null) event.id(String.valueOf(id));
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter); // pestaña cerrada
            }
        }
    }

    private static String adminKey(Long adminId) {
        return "ADMIN:" + adminId;
    }

    private static String chatKey(boolean admin, Long userId) {
        return (admin ? "CHAT:ADMIN:" : "CHAT:CLIENT:") + userId;
    }

    private static String clientKey(Long clientId) {
        return "CLIENT:" + clientId;
    }
}
