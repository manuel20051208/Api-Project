package com.apiproject.security;

import com.apiproject.services.auth.PasswordResetService;
import com.apiproject.services.auth.PasswordResetService.IssuedReset;
import com.apiproject.services.auth.RefreshTokenService;
import com.apiproject.services.auth.mail.PasswordResetMailer;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * V18: olvide mi contrasena. Sin @Transactional a proposito: el correo sale AFTER_COMMIT,
 * asi que los datos se guardan de verdad y se borran en @AfterEach.
 * El mailer real se reemplaza por un mock para ver que link se mando.
 */
@SpringBootTest
class PasswordResetFlowTest {

    private static final String EMAIL = "reset-flow@test.local";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordResetService passwordResetService;
    @Autowired private RefreshTokenService refreshTokenService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @MockitoBean private PasswordResetMailer mailer;

    @AfterEach
    void cleanup() {
        jdbc.update("""
                DELETE FROM password_reset_tokens WHERE (account_type = 'CLIENT' AND user_id IN (SELECT id FROM clients WHERE email ILIKE ?))
                                                     OR (account_type = 'ADMIN'  AND user_id IN (SELECT id FROM users   WHERE email ILIKE ?))
                """, EMAIL, EMAIL);
        jdbc.update("DELETE FROM refresh_tokens WHERE (account_type = 'CLIENT' AND user_id IN (SELECT id FROM clients WHERE email ILIKE ?))"
                + " OR (account_type = 'ADMIN' AND user_id IN (SELECT id FROM users WHERE email ILIKE ?))", EMAIL, EMAIL);
        jdbc.update("DELETE FROM clients WHERE email ILIKE ?", EMAIL);
        jdbc.update("DELETE FROM users WHERE email ILIKE ?", EMAIL);
    }

    private long client(String password) {
        return jdbc.queryForObject("INSERT INTO clients (full_name, email, password) VALUES ('Cliente Reset', ?, ?) RETURNING id",
                Long.class, EMAIL, passwordEncoder.encode(password));
    }

    private long admin(String password) {
        return jdbc.queryForObject("INSERT INTO users (full_name, email, password) VALUES ('Admin Reset', ?, ?) RETURNING id",
                Long.class, EMAIL, passwordEncoder.encode(password));
    }

    private String storedPassword(String table, long id) {
        return jdbc.queryForObject("SELECT password FROM " + table + " WHERE id = ?", String.class, id);
    }

    @Test
    void flujoCompleto_cliente_cambiaLaClave_yCierraSesiones() {
        long id = client("vieja-clave-1");
        String refresh = refreshTokenService.issue(id, "CLIENT");

        // mayusculas distintas: igual encuentra la cuenta
        List<IssuedReset> issued = passwordResetService.createResetCodes("  RESET-FLOW@test.local ");
        assertEquals(1, issued.size());
        assertEquals("CLIENT", issued.getFirst().accountType());

        String code = issued.getFirst().code();
        assertTrue(code.matches("\\d{6}"), code);
        passwordResetService.resetPassword(" reset-FLOW@test.local", code, "nueva-clave-2");

        assertTrue(passwordEncoder.matches("nueva-clave-2", storedPassword("clients", id)));
        // el refresh de antes ya no sirve
        assertThrows(ResponseStatusException.class, () -> refreshTokenService.refresh(refresh));
        // el mismo codigo no se puede usar dos veces
        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, code, "otra-clave-3"));
    }

    @Test
    void pedirOtroCodigo_invalidaElAnterior() {
        long id = admin("vieja-clave-1");
        String first = passwordResetService.createResetCodes(EMAIL).getFirst().code();
        String second = passwordResetService.createResetCodes(EMAIL).getFirst().code();

        if (!first.equals(second)) { // 1 en un millon: salieron iguales
            assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, first, "otra-clave-3"));
        }
        passwordResetService.resetPassword(EMAIL, second, "nueva-clave-2");
        assertTrue(passwordEncoder.matches("nueva-clave-2", storedPassword("users", id)));
    }

    @Test
    void codigoVencido_inventado_deOtroCorreo_yClaveCorta_son400() {
        client("vieja-clave-1");
        String raw = passwordResetService.createResetCodes(EMAIL).getFirst().code();

        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, raw, "corta"));
        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, "codigo", "nueva-clave-2"));
        assertBadRequest(() -> passwordResetService.resetPassword("otro@test.local", raw, "nueva-clave-2"));
        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, raw, "x".repeat(73)));

        jdbc.update("UPDATE password_reset_tokens SET expires_at = now() - INTERVAL '1 minute' WHERE user_id IN (SELECT id FROM clients WHERE email = ?)", EMAIL);
        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, raw, "nueva-clave-2"));
    }

    @Test
    void mismoCorreoAdminYCliente_unEnlacePorCuenta_yLimiteDe3Cada15Min() {
        admin("a-clave-123");
        client("c-clave-123");

        assertEquals(2, passwordResetService.createResetCodes(EMAIL).size());
        passwordResetService.createResetCodes(EMAIL);
        passwordResetService.createResetCodes(EMAIL);
        assertEquals(0, passwordResetService.createResetCodes(EMAIL).size()); // 4.a solicitud: ignorada
    }

    @Test
    void endpoints_publicos_respuestaIgualExistaONo_yCorreoConElCodigo() throws Exception {
        long id = client("vieja-clave-1");
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();

        String existing = mvc.perform(post("/api/auth/forgot-password").contentType("application/json")
                        .content("{\"email\":\"" + EMAIL + "\"}"))
                .andReturn().getResponse().getContentAsString();
        var missing = mvc.perform(post("/api/auth/forgot-password").contentType("application/json")
                        .content("{\"email\":\"nadie-existe@test.local\"}"))
                .andReturn().getResponse();
        assertEquals(202, missing.getStatus());
        assertEquals(existing, missing.getContentAsString());   // no revela si el correo existe

        // el correo sale despues del commit, en otro hilo
        var captured = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mailer, timeout(5000).times(1)).send(eq(EMAIL), eq("Cliente Reset"), captured.capture(), eq(Duration.ofMinutes(30)));
        String code = captured.getValue();
        assertTrue(code.matches("\\d{6}"), code);

        assertEquals(400, mvc.perform(post("/api/auth/reset-password").contentType("application/json")
                .content("{\"email\":\"" + EMAIL + "\",\"code\":\"" + code + "\",\"newPassword\":\"corta\"}")).andReturn().getResponse().getStatus());
        assertEquals(204, mvc.perform(post("/api/auth/reset-password").contentType("application/json")
                .content("{\"email\":\"" + EMAIL + "\",\"code\":\"" + code + "\",\"newPassword\":\"nueva-clave-2\"}")).andReturn().getResponse().getStatus());
        assertTrue(passwordEncoder.matches("nueva-clave-2", storedPassword("clients", id)));

        assertEquals(400, mvc.perform(post("/api/auth/forgot-password").contentType("application/json")
                .content("{\"email\":\"  \"}")).andReturn().getResponse().getStatus());
    }

    @Test
    void cincoFallos_matanElCodigo_aunqueDespuesLlegueElCorrecto() {
        long id = client("vieja-clave-1");
        String code = passwordResetService.createResetCodes(EMAIL).getFirst().code();
        String wrong = String.format("%06d", (Integer.parseInt(code) + 1) % 1_000_000);

        for (int i = 0; i < 5; i++) {
            assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, wrong, "nueva-clave-2"));
        }
        assertBadRequest(() -> passwordResetService.resetPassword(EMAIL, code, "nueva-clave-2"));
        assertTrue(passwordEncoder.matches("vieja-clave-1", storedPassword("clients", id)));
    }

    private static void assertBadRequest(org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call);
        assertEquals(400, ex.getStatusCode().value());
    }
}
