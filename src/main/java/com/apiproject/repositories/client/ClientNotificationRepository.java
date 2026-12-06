package com.apiproject.repositories.client;

import com.apiproject.entities.client.ClientNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** Traemos las notificaciones del cliente por tramos y registramos cuáles ya leyó. */
public interface ClientNotificationRepository extends JpaRepository<ClientNotification, Long> {

    /** Las mas nuevas primero; beforeId para paginar hacia atras (null = desde la ultima). */
    @Query(value = """
            SELECT * FROM client_notifications
            WHERE client_id = :clientId AND (CAST(:beforeId AS BIGINT) IS NULL OR id < :beforeId)
            ORDER BY id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<ClientNotification> findLatest(@Param("clientId") Long clientId, @Param("beforeId") Long beforeId,
                                        @Param("limit") int limit);

    /** Las que llegaron despues de sinceId (para ponerse al dia tras reconectar el SSE), en orden. */
    @Query(value = """
            SELECT * FROM client_notifications
            WHERE client_id = :clientId AND id > :sinceId
            ORDER BY id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<ClientNotification> findSince(@Param("clientId") Long clientId, @Param("sinceId") Long sinceId,
                                       @Param("limit") int limit);

    long countByClientIdAndReadAtIsNull(Long clientId);

    // Marcamos como leído solo lo que pertenece al usuario indicado.
    @Modifying
    @Query(value = "UPDATE client_notifications SET read_at = :now WHERE id = :id AND client_id = :clientId AND read_at IS NULL",
            nativeQuery = true)
    int markRead(@Param("id") Long id, @Param("clientId") Long clientId, @Param("now") LocalDateTime now);

    // Marcamos como leído solo lo que pertenece al usuario indicado.
    @Modifying
    @Query(value = "UPDATE client_notifications SET read_at = :now WHERE client_id = :clientId AND read_at IS NULL",
            nativeQuery = true)
    int markAllRead(@Param("clientId") Long clientId, @Param("now") LocalDateTime now);

    boolean existsByIdAndClientId(Long id, Long clientId);
}
