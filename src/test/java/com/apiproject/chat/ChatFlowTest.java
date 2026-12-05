package com.apiproject.chat;

import com.apiproject.DTOs.Chat.ChatConversationDTO;
import com.apiproject.DTOs.Chat.ChatMessageDTO;
import com.apiproject.DTOs.Chat.ChatStreamEvents;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.services.admin.NotificationStreamHub;
import com.apiproject.services.chat.ChatService;
import com.apiproject.services.chat.ChatService.Party;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * V30: chat cliente <-> tienda contra la base real. Sin @Transactional: el SSE sale despues del
 * commit, asi que los datos se guardan de verdad y se borran al final.
 */
@SpringBootTest
class ChatFlowTest {

    private static final String ADMIN_EMAIL = "chat-admin@test.local";
    private static final String CLIENT_EMAIL = "chat-client@test.local";
    private static final String OTHER_EMAIL = "chat-other@test.local";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChatService chat;
    @MockitoBean private NotificationStreamHub hub;

    private Party admin;
    private Party client;
    private Party other;

    @BeforeEach
    void seed() {
        cleanup();
        admin = new Party(jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name) "
                + "VALUES ('Dueno', ?, 'x', 'Tienda Chat') RETURNING id", Long.class, ADMIN_EMAIL), true);
        client = new Party(jdbc.queryForObject("INSERT INTO clients (full_name, email, password) "
                + "VALUES ('Ana Chat', ?, 'x') RETURNING id", Long.class, CLIENT_EMAIL), false);
        other = new Party(jdbc.queryForObject("INSERT INTO clients (full_name, email, password) "
                + "VALUES ('Intruso', ?, 'x') RETURNING id", Long.class, OTHER_EMAIL), false);
    }

    @AfterEach
    void cleanup() {
        // cascade: conversaciones y mensajes
        jdbc.update("DELETE FROM products WHERE id_users IN (SELECT id FROM users WHERE email = ?)", ADMIN_EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", ADMIN_EMAIL);
        jdbc.update("DELETE FROM clients WHERE email IN (?, ?)", CLIENT_EMAIL, OTHER_EMAIL);
    }

    @Test
    void abrirChat_esIdempotente_yGuardaElPrimerMensaje() {
        ChatConversationDTO first = chat.start(client.id(), admin.id(), null, "  Hola, tienen talla M?  ");
        ChatConversationDTO again = chat.start(client.id(), admin.id(), null, null);

        assertEquals(first.id(), again.id());
        assertEquals("Tienda Chat", first.businessName());
        assertEquals("Ana Chat", first.clientName());
        assertEquals("Hola, tienen talla M?", first.lastMessage().body());
        assertEquals("CLIENT", first.lastMessage().senderRole());
        assertEquals(0, first.unreadCount()); // lo escribio el propio cliente
        assertNull(again.productId());
        assertEquals(1, chat.messages(client, first.id(), null, null, 30).size());
    }

    @Test
    void mensajes_llegan_cuentanNoLeidos_yElVistoAvisaAlOtro() {
        long id = chat.start(client.id(), admin.id(), null, "Hola").id();
        chat.send(client, id, "Sigue disponible?");

        assertEquals(2, chat.unreadCount(admin));
        assertEquals(2, chat.inbox(admin, 0, 30).getFirst().unreadCount());
        // MESSAGE va a las dos partes (quien envia lo ve en sus otras pestanas)
        verify(hub, times(2)).pushChat(eq(true), eq(admin.id()), eq(ChatStreamEvents.MESSAGE), any());
        verify(hub, times(2)).pushChat(eq(false), eq(client.id()), eq(ChatStreamEvents.MESSAGE), any());

        ChatMessageDTO reply = chat.send(admin, id, "Si, quedan 3");
        assertEquals("ADMIN", reply.senderRole());
        assertEquals(admin.id(), reply.senderId());
        verify(hub).pushChat(eq(false), eq(client.id()), eq(ChatStreamEvents.MESSAGE),
                eq(ChatStreamEvents.Message.of(reply)));

        assertEquals(2, chat.markRead(admin, id));
        assertEquals(0, chat.unreadCount(admin));
        assertEquals(1, chat.unreadCount(client)); // la respuesta del admin sigue sin leer
        verify(hub).pushChat(eq(false), eq(client.id()), eq(ChatStreamEvents.READ), any(ChatStreamEvents.Read.class));
        verify(hub, never()).pushChat(eq(true), any(), eq(ChatStreamEvents.READ), any());

        chat.typing(client, id);
        verify(hub).pushChat(eq(true), eq(admin.id()), eq(ChatStreamEvents.TYPING),
                eq(new ChatStreamEvents.Typing("TYPING", id, "CLIENT")));
        assertEquals(0, chat.markRead(admin, id)); // idempotente
    }

    @Test
    void productId_debeSerDeLaTienda_yQuedaComoContexto() {
        long product = jdbc.queryForObject("INSERT INTO products (name, price, stock, category, id_users) "
                + "VALUES ('Camisa Chat', 10, 5, 'ROPA', ?) RETURNING id", Long.class, admin.id());
        long foreign = jdbc.queryForObject("INSERT INTO users (full_name, email, password) "
                + "VALUES ('Otro', 'chat-admin2@test.local', 'x') RETURNING id", Long.class);
        try {
            assertThrows(ResourceNotFoundException.class, () -> chat.start(client.id(), foreign, product, null));
            ChatConversationDTO c = chat.start(client.id(), admin.id(), product, null);
            assertEquals(product, c.productId());
            assertEquals("Camisa Chat", c.productName());
            assertNull(c.lastMessage());
            assertEquals(c.id(), chat.start(client.id(), admin.id(), null, null).id()); // reabrir sin producto no lo borra
            assertEquals(product, chat.get(client, c.id()).productId());
        } finally {
            jdbc.update("DELETE FROM users WHERE id = ?", foreign);
        }
    }

    @Test
    void historial_paginaHaciaAtras_yAfterIdPoneAlDia() {
        long id = chat.start(client.id(), admin.id(), null, null).id();
        for (int i = 1; i <= 5; i++) chat.send(i % 2 == 0 ? admin : client, id, "m" + i);

        List<ChatMessageDTO> latest = chat.messages(client, id, null, null, 2);
        assertEquals(List.of("m5", "m4"), latest.stream().map(ChatMessageDTO::body).toList());
        List<ChatMessageDTO> older = chat.messages(client, id, latest.getLast().id(), null, 2);
        assertEquals(List.of("m3", "m2"), older.stream().map(ChatMessageDTO::body).toList());
        List<ChatMessageDTO> after = chat.messages(admin, id, null, older.getFirst().id(), 30);
        assertEquals(List.of("m4", "m5"), after.stream().map(ChatMessageDTO::body).toList());
    }

    @Test
    void quienNoEsParte_recibe404_aunqueSuIdCoincida() {
        long id = chat.start(client.id(), admin.id(), null, "Hola").id();

        assertThrows(ResourceNotFoundException.class, () -> chat.messages(other, id, null, null, 30));
        assertThrows(ResourceNotFoundException.class, () -> chat.send(other, id, "hola"));
        // un admin cuyo id es igual al del cliente no entra: el chequeo es por rol
        assertThrows(ResourceNotFoundException.class, () -> chat.get(new Party(client.id(), true), id));
        assertTrue(chat.inbox(other, 0, 30).isEmpty());
    }

    @Test
    void validaciones() {
        long id = chat.start(client.id(), admin.id(), null, null).id();
        assertThrows(ResponseStatusException.class, () -> chat.send(client, id, "   "));
        assertThrows(ResponseStatusException.class, () -> chat.send(client, id, "x".repeat(2001)));
        assertThrows(ResourceNotFoundException.class, () -> chat.start(client.id(), -1L, null, null));
    }
}
