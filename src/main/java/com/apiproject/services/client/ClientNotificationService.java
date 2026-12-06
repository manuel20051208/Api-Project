package com.apiproject.services.client;

import com.apiproject.DTOs.Client.ClientNotificationResponseDTO;
import com.apiproject.entities.client.ClientNotification;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.client.ClientNotificationRepository;
import com.apiproject.services.admin.NotificationStreamHub;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Notificaciones del cliente: se guardan y se empujan por SSE cuando la transaccion hace commit. */
@Service
@RequiredArgsConstructor
public class ClientNotificationService {

    public static final String COMPRA_CONFIRMADA = "COMPRA_CONFIRMADA";
    public static final String CUPON_ASIGNADO = "CUPON_ASIGNADO";
    public static final String VENTA_CANCELADA = "VENTA_CANCELADA";
    // V28: contrataciones de profesionales (las dos partes son clientes)
    public static final String CONTRATACION_NUEVA = "CONTRATACION_NUEVA";
    public static final String CONTRATACION_ACEPTADA = "CONTRATACION_ACEPTADA";
    public static final String CONTRATACION_RECHAZADA = "CONTRATACION_RECHAZADA";
    public static final String CONTRATACION_COMPLETADA = "CONTRATACION_COMPLETADA";
    public static final String CONTRATACION_CANCELADA = "CONTRATACION_CANCELADA";
    public static final String RESENA_RECIBIDA = "RESENA_RECIBIDA";
    static final int MAX_LIMIT = 100;

    private final ClientNotificationRepository repository;
    private final NotificationStreamHub hub;

    @Transactional
    // Guardamos el aviso del cliente para que pueda consultarlo aunque no tenga SSE abierto.
    public ClientNotification notify(Long clientId, String type, String message) {
        ClientNotification n = new ClientNotification();
        n.setClientId(clientId);
        n.setType(type);
        n.setMessage(message.length() > 500 ? message.substring(0, 500) : message);
        n.setCreatedAt(LocalDateTime.now());
        ClientNotification saved = repository.save(n);
        Runnable push = () -> hub.pushToClient(ClientNotificationResponseDTO.fromEntity(saved));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                // Empujamos los avisos pendientes solo cuando la transaccion ya quedo confirmada.
                public void afterCommit() {
                    push.run();
                }
            });
        } else {
            push.run();
        }
        return saved;
    }

    @Transactional(readOnly = true)
    // Traemos avisos con cursores para cargar nuevos o anteriores sin repetirlos.
    public List<ClientNotificationResponseDTO> list(Long clientId, Long sinceId, Long beforeId, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_LIMIT);
        }
        List<ClientNotification> rows = sinceId != null
                ? repository.findSince(clientId, sinceId, limit)
                : repository.findLatest(clientId, beforeId, limit);
        return rows.stream().map(ClientNotificationResponseDTO::fromEntity).toList();
    }

    @Transactional(readOnly = true)
    // Contamos los avisos del cliente que siguen sin leer.
    public long unreadCount(Long clientId) {
        return repository.countByClientIdAndReadAtIsNull(clientId);
    }

    /** Idempotente; 404 si no existe o es de otro cliente. */
    @Transactional
    public void markRead(Long id, Long clientId) {
        if (repository.markRead(id, clientId, LocalDateTime.now()) == 0
                && !repository.existsByIdAndClientId(id, clientId)) {
            throw new ResourceNotFoundException("Notification not found: " + id);
        }
    }

    @Transactional
    // Marcamos de una vez todos los avisos pendientes del cliente.
    public int markAllRead(Long clientId) {
        return repository.markAllRead(clientId, LocalDateTime.now());
    }
}
