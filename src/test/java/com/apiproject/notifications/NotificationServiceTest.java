package com.apiproject.notifications;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
import com.apiproject.entities.admin.Notification;
import com.apiproject.events.PurchaseCompletedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.services.admin.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Que notificaciones genera una compra y como se leen/marcan. Postgres real, todo se revierte. */
@SpringBootTest
@Transactional
class NotificationServiceTest {

    @Autowired private NotificationService notificationService;
    @Autowired private JdbcTemplate jdbc;

    private long adminId;
    private long otherAdminId;
    private long clientId;

    @BeforeEach
    void seed() {
        adminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES ('notif-admin@test.local', 'x') RETURNING id", Long.class);
        otherAdminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES ('notif-other@test.local', 'x') RETURNING id", Long.class);
        clientId = jdbc.queryForObject(
                "INSERT INTO clients (full_name, email) VALUES ('Ana', 'notif-client@test.local') RETURNING id", Long.class);
    }

    private PurchaseCompletedEvent purchase(int quantity, int stockAfter, boolean secondHand) {
        return new PurchaseCompletedEvent(clientId, "Ana", secondHand, LocalDateTime.now(), List.of(
                new PurchaseCompletedEvent.Line(adminId, 1L, "Teclado", quantity, stockAfter, new BigDecimal("90.00"))));
    }

    private static List<String> types(List<Notification> list) {
        return list.stream().map(Notification::getType).toList();
    }

    @Test
    void primeraCompraQueCruzaElUmbral_ventaClienteNuevoYStockBajo() {
        List<Notification> created = notificationService.createFromPurchase(purchase(6, 4, false)); // 10 -> 4

        assertEquals(List.of("VENTA_NUEVA", "CLIENTE_NUEVO", "STOCK_BAJO"), types(created));
        assertTrue(created.getFirst().getMessage().contains("Ana compro 6 unidad(es) por $90.00"));
        assertTrue(created.get(2).getMessage().contains("quedan 4 de Teclado"));
        assertTrue(created.stream().allMatch(n -> n.getAdminId() == adminId));
    }

    @Test
    void clienteQueYaCompro_yStockYaBajo_soloVentaNueva() {
        jdbc.update("INSERT INTO sh_sales (client_id, user_id, total_amount, discount, created_at) VALUES (?, ?, 10, 0, now() - INTERVAL '2 days')",
                clientId, adminId);

        List<Notification> created = notificationService.createFromPurchase(purchase(1, 3, true)); // 4 -> 3: ya estaba bajo

        assertEquals(List.of("VENTA_NUEVA"), types(created));
        assertTrue(created.getFirst().getMessage().startsWith("Nueva venta de segunda mano"));
    }

    @Test
    void carritoConDosTiendas_cadaUnaRecibeLaSuya() {
        PurchaseCompletedEvent event = new PurchaseCompletedEvent(clientId, "Ana", false, LocalDateTime.now(), List.of(
                new PurchaseCompletedEvent.Line(adminId, 1L, "Teclado", 1, 20, new BigDecimal("10.00")),
                new PurchaseCompletedEvent.Line(otherAdminId, 2L, "Mouse", 2, 20, new BigDecimal("30.00"))));

        notificationService.createFromPurchase(event);

        assertEquals(2, notificationService.unreadCount(adminId));      // venta + cliente nuevo
        assertEquals(2, notificationService.unreadCount(otherAdminId));
        assertTrue(notificationService.list(otherAdminId, null, null, 10).stream()
                .anyMatch(n -> n.tipo().equals("VENTA_NUEVA") && n.mensaje().contains("2 unidad(es) por $30.00")));
    }

    @Test
    void listarMarcarYAislamientoEntreAdmins() {
        List<Notification> created = notificationService.createFromPurchase(purchase(6, 4, false));
        long firstId = created.getFirst().getId();

        List<NotificationResponseDTO> latest = notificationService.list(adminId, null, null, 10);
        assertEquals(3, latest.size());
        assertTrue(latest.getFirst().id() > latest.getLast().id(), "mas nuevas primero");
        assertEquals(2, notificationService.list(adminId, firstId, null, 10).size(), "sinceId trae las posteriores");

        assertThrows(ResourceNotFoundException.class, () -> notificationService.markRead(firstId, otherAdminId));
        notificationService.markRead(firstId, adminId);
        notificationService.markRead(firstId, adminId); // idempotente
        assertEquals(2, notificationService.unreadCount(adminId));
        assertEquals(2, notificationService.markAllRead(adminId));
        assertEquals(0, notificationService.unreadCount(adminId));
    }
}
