package com.apiproject.notifications;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
import com.apiproject.security.JwtService;
import com.apiproject.services.admin.NotificationStreamHub;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** SSE de punta a punta con la cadena de seguridad real: formato que parsea hooks/use-notifications.ts. */
@SpringBootTest
class NotificationStreamTest {

    private static final long ADMIN_ID = 900_101L;

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JwtService jwtService;
    @Autowired private NotificationStreamHub hub;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    @Test
    void adminRecibeElEventoConNombreTipoYDataJson() throws Exception {
        String token = jwtService.generateAdminToken(ADMIN_ID, "stream-admin@test.local", "ADMIN");
        MvcResult result = mvc.perform(get("/api/notification/stream")
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "text/event-stream"))
                .andReturn();
        assertTrue(result.getRequest().isAsyncStarted(), "el stream queda abierto");

        hub.push(new NotificationResponseDTO(77L, ADMIN_ID, "VENTA_NUEVA", "Nueva venta: Ana compro 1 unidad(es) por $10.00",
                false, LocalDateTime.of(2026, 11, 30, 12, 0)));
        hub.push(new NotificationResponseDTO(78L, 999L, "VENTA_NUEVA", "de otra tienda", false, LocalDateTime.now()));

        String body = result.getResponse().getContentAsString();
        assertTrue(body.contains("event:VENTA_NUEVA"), body);
        assertTrue(body.contains("id:77"), body);
        assertTrue(body.contains("\"mensaje\":\"Nueva venta: Ana compro 1 unidad(es) por $10.00\""), body);
        assertTrue(body.contains("\"adminId\":" + ADMIN_ID), body);
        assertFalse(body.contains("de otra tienda"), "solo recibe lo de su tienda");
    }

    @Test
    void sinTokenOComoCliente_noAbreElStream() throws Exception {
        assertEquals(401, mvc.perform(get("/api/notification/stream")).andReturn().getResponse().getStatus());
        String clientToken = jwtService.generateClientToken(900_102L, "stream-client@test.local", "CLIENT");
        assertEquals(403, mvc.perform(get("/api/notification/stream").header("Authorization", "Bearer " + clientToken))
                .andReturn().getResponse().getStatus());
    }
}
