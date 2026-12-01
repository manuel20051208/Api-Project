package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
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
 * Conexiones SSE abiertas por admin (una por pestaña). Vive en memoria: con una sola
 * instancia del backend alcanza; si se escala a varias, cambiar por pub/sub (Redis/Postgres NOTIFY).
 */
@Slf4j
@Component
public class NotificationStreamHub {

    static final long TIMEOUT_MS = 30 * 60 * 1000L;   // el front reconecta solo al cerrarse
    static final int MAX_CONNECTIONS_PER_ADMIN = 5;    // evita fugas si una pestaña no cierra bien

    private final Map<Long, List<SseEmitter>> emittersByAdmin = new ConcurrentHashMap<>();

    public SseEmitter register(Long adminId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        List<SseEmitter> emitters = emittersByAdmin.computeIfAbsent(adminId, id -> new CopyOnWriteArrayList<>());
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

    /** Evento con nombre = tipo y data JSON {id, adminId, tipo, mensaje, leida, timestamp}. */
    public void push(NotificationResponseDTO notification) {
        List<SseEmitter> emitters = emittersByAdmin.getOrDefault(notification.adminId(), List.of());
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .id(String.valueOf(notification.id()))
                        .name(notification.tipo())
                        .data(notification, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter); // pestaña cerrada
            }
        }
    }

    /** Latido cada 25 s: mantiene viva la conexion tras proxies y limpia las muertas. */
    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        emittersByAdmin.values().forEach(emitters -> {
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
        return emittersByAdmin.getOrDefault(adminId, List.of()).size();
    }
}
