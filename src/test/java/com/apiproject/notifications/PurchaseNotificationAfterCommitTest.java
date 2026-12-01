package com.apiproject.notifications;

import com.apiproject.events.PurchaseCompletedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * El listener escribe SOLO si la compra hace commit. Este test necesita commits reales,
 * asi que crea su propio admin y lo borra al final (las notificaciones caen en cascada).
 */
@SpringBootTest
class PurchaseNotificationAfterCommitTest {

    @Autowired private ApplicationEventPublisher eventPublisher;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private JdbcTemplate jdbc;

    private long adminId;
    private long clientId;

    @BeforeEach
    void seed() {
        adminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES ('after-commit-admin@test.local', 'x') RETURNING id", Long.class);
        clientId = jdbc.queryForObject(
                "INSERT INTO clients (full_name, email) VALUES ('Bea', 'after-commit-client@test.local') RETURNING id", Long.class);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE id = ?", adminId);
        jdbc.update("DELETE FROM clients WHERE id = ?", clientId);
    }

    private PurchaseCompletedEvent event() {
        return new PurchaseCompletedEvent(clientId, "Bea", false, LocalDateTime.now(), List.of(
                new PurchaseCompletedEvent.Line(adminId, 1L, "Silla", 1, 50, new BigDecimal("25.00"))));
    }

    private int notifications() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE admin_id = ?", Integer.class, adminId);
    }

    @Test
    void compraRevertida_noNotifica() {
        transactionTemplate.executeWithoutResult(status -> {
            eventPublisher.publishEvent(event());
            status.setRollbackOnly();
        });
        assertEquals(0, notifications());
    }

    @Test
    void compraConfirmada_notifica() {
        transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(event()));
        assertEquals(2, notifications()); // VENTA_NUEVA + CLIENTE_NUEVO
    }
}
