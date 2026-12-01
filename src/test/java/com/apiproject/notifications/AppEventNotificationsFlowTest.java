package com.apiproject.notifications;

import com.apiproject.events.AppEvents;
import com.apiproject.security.JwtService;
import com.apiproject.services.admin.NotificationService;
import com.apiproject.services.auth.mail.BrandedMailer;
import com.apiproject.services.auth.mail.MailTemplates;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/**
 * V22: notificaciones del cliente, eventos nuevos del admin y correos por evento.
 * Sin @Transactional: los listeners corren en su propia transaccion (REQUIRES_NEW) y los
 * correos en otro hilo, asi que los datos se guardan de verdad y se borran en @AfterEach.
 */
@SpringBootTest
class AppEventNotificationsFlowTest {

    private static final String ADMIN_EMAIL = "events-admin@test.local";
    private static final String CLIENT_EMAIL = "events-client@test.local";

    @Autowired private ApplicationEventPublisher publisher;
    @Autowired private NotificationService notificationService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwtService;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @MockitoBean private BrandedMailer mailer;

    private MockMvc mvc;
    private long adminId;
    private long clientId;

    @BeforeEach
    void seed() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
        adminId = jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name, email_verified) "
                + "VALUES ('Admin', ?, 'x', 'Tienda Uno', TRUE) RETURNING id", Long.class, ADMIN_EMAIL);
        clientId = jdbc.queryForObject("INSERT INTO clients (full_name, email, password, email_verified) "
                + "VALUES ('Ana', ?, 'x', TRUE) RETURNING id", Long.class, CLIENT_EMAIL);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM clients WHERE email = ?", CLIENT_EMAIL);   // cascade: client_notifications
        jdbc.update("DELETE FROM users WHERE email = ?", ADMIN_EMAIL);      // cascade: notifications, cupons
    }

    private List<String> clientMessages(String type) {
        return jdbc.queryForList("SELECT message FROM client_notifications WHERE client_id = ? AND type = ?",
                String.class, clientId, type);
    }

    private List<String> adminMessages(String type) {
        return jdbc.queryForList("SELECT message FROM notifications WHERE admin_id = ? AND type = ?",
                String.class, adminId, type);
    }

    @Test
    void cuponAsignado_notificaAlCliente_yLeMandaCorreo() {
        publisher.publishEvent(new AppEvents.CouponAssigned(adminId, "Tienda Uno", "producto", "PROMO10",
                new BigDecimal("10.00"), LocalDateTime.of(2027, 1, 15, 23, 59), List.of(clientId, clientId)));

        List<String> messages = clientMessages("CUPON_ASIGNADO");
        assertEquals(1, messages.size(), "un cliente repetido recibe una sola");
        assertEquals("La tienda Tienda Uno te envio el cupon PROMO10 (10% de descuento en productos), vence el 15/01/2027",
                messages.getFirst());

        ArgumentCaptor<MailTemplates.Content> content = ArgumentCaptor.forClass(MailTemplates.Content.class);
        verify(mailer, timeout(5000)).send(eq(CLIENT_EMAIL), contains("10%"), content.capture());
        assertTrue(content.getValue().rows().contains(new MailTemplates.Row("Codigo", "PROMO10")));
    }

    @Test
    void cancelacion_delCliente_avisaALaTienda_yLaDeLaTienda_alCliente() {
        publisher.publishEvent(new AppEvents.SaleCancelled(41L, false, adminId, clientId, false, true, 2, new BigDecimal("50")));
        assertEquals(List.of("Ana cancelo la compra #41. Reembolso: $50.00"), adminMessages("VENTA_CANCELADA"));
        assertTrue(clientMessages("VENTA_CANCELADA").isEmpty());
        verify(mailer, after(300).never()).send(any(), any(), any()); // el cliente ya lo sabe

        publisher.publishEvent(new AppEvents.SaleCancelled(42L, true, adminId, clientId, true, false, 1, new BigDecimal("7.5")));
        assertEquals(List.of("La tienda Tienda Uno cancelo parcialmente la compra #42 (segunda mano). Reembolso: $7.50"),
                clientMessages("VENTA_CANCELADA"));
        verify(mailer, timeout(5000)).send(eq(CLIENT_EMAIL), contains("#42"), any());
    }

    @Test
    void resenaNueva_avisaALaTienda() {
        publisher.publishEvent(new AppEvents.ReviewCreated(adminId, clientId, 1L, "Teclado", 4));

        assertEquals(List.of("Ana dejo una resena de 4 estrella(s) en Teclado"), adminMessages("RESENA_NUEVA"));
    }

    @Test
    void cuponQueVenceEnTresDias_avisaUnaVez() {
        jdbc.update("INSERT INTO cupons (cupon_code, cupon_date_limit, discount, quantity, user_id) VALUES ('VENCE3', ?, 5, 10, ?)",
                LocalDateTime.now().plusDays(NotificationService.COUPON_EXPIRY_NOTICE_DAYS).withHour(12), adminId);
        jdbc.update("INSERT INTO cupons (cupon_code, cupon_date_limit, discount, quantity, user_id) VALUES ('VENCE9', ?, 5, 10, ?)",
                LocalDateTime.now().plusDays(9), adminId);

        notificationService.notifyExpiringCoupons();

        List<String> messages = adminMessages("CUPON_POR_VENCER");
        assertEquals(1, messages.size());
        assertTrue(messages.getFirst().startsWith("Tu cupon de producto VENCE3 vence el "));
    }

    @Test
    void endpointsDelCliente_listanMarcan_ySonSoloDeClientes() throws Exception {
        publisher.publishEvent(new AppEvents.ReviewCreated(adminId, clientId, 1L, "Teclado", 5)); // de admin: no cuenta
        publisher.publishEvent(new AppEvents.SaleCancelled(43L, false, adminId, clientId, true, true, 1, BigDecimal.ONE));
        String client = "Bearer " + jwtService.generateClientToken(clientId, CLIENT_EMAIL, "CLIENT");
        String admin = "Bearer " + jwtService.generateAdminToken(adminId, ADMIN_EMAIL, "ADMIN");

        String list = mvc.perform(get("/api/client-notification").header("Authorization", client))
                .andReturn().getResponse().getContentAsString();
        assertTrue(list.contains("\"tipo\":\"VENTA_CANCELADA\"") && list.contains("\"clientId\":" + clientId), list);
        assertEquals("{\"unread\":1}", mvc.perform(get("/api/client-notification/unread-count").header("Authorization", client))
                .andReturn().getResponse().getContentAsString());
        assertEquals(200, mvc.perform(patch("/api/client-notification/read-all").header("Authorization", client))
                .andReturn().getResponse().getStatus());
        assertEquals("{\"unread\":0}", mvc.perform(get("/api/client-notification/unread-count").header("Authorization", client))
                .andReturn().getResponse().getContentAsString());

        assertEquals(403, mvc.perform(get("/api/client-notification").header("Authorization", admin))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/notification").header("Authorization", client))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void plantillaHtml_escapaTextoDinamico() {
        MailTemplates.Brand brand = new MailTemplates.Brand("Biz<Admin>", "red;}", "http://localhost:3000");
        String html = MailTemplates.html(brand, new MailTemplates.Content("pre", "Titulo", "<script>x</script>",
                List.of("a & b"), List.of(new MailTemplates.Row("Producto", "<b>Teclado</b>")), "Ir", "http://x/?a=1&b=2", null));

        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;b&gt;Teclado&lt;/b&gt;"));
        assertTrue(html.contains("Biz&lt;Admin&gt;"));
        assertTrue(html.contains("href=\"http://x/?a=1&amp;b=2\""));
        assertTrue(html.contains("background:#111827"), "color invalido -> color por defecto");
    }
}
