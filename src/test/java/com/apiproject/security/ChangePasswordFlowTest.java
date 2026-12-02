package com.apiproject.security;

import com.apiproject.services.admin.UserService;
import com.apiproject.services.auth.RefreshTokenService;
import com.apiproject.services.client.ClientService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/**
 * Cambiar la contrasena estando logueado (admin y cliente), por HTTP con un token real:
 * despues del 204 la nueva sirve para el login, la vieja no, y el refresh de antes se revoca.
 */
@SpringBootTest
class ChangePasswordFlowTest {

    private static final String EMAIL = "change-pass-flow@test.local";
    private static final String ADMIN_PATH = "/api/user/change-password";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserService userService;
    @Autowired private ClientService clientService;
    @Autowired private RefreshTokenService refreshTokenService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM refresh_tokens WHERE (account_type = 'CLIENT' AND user_id IN (SELECT id FROM clients WHERE email = ?))"
                + " OR (account_type = 'ADMIN' AND user_id IN (SELECT id FROM users WHERE email = ?))", EMAIL, EMAIL);
        jdbc.update("DELETE FROM clients WHERE email = ?", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    private void insert(String table, String password) {
        jdbc.update("INSERT INTO " + table + " (full_name, email, password, email_verified) VALUES ('Cambio Clave', ?, ?, TRUE)",
                EMAIL, passwordEncoder.encode(password));
    }

    private int change(String path, String token, String current, String next) throws Exception {
        return mvc.perform(patch(path).header("Authorization", "Bearer " + token).contentType("application/json")
                        .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void admin_cambiaLaClave_laNuevaEntraYLaViejaNo() throws Exception {
        insert("users", "vieja-clave-1");
        var login = userService.login(EMAIL, "vieja-clave-1");

        assertEquals(400, change(ADMIN_PATH, login.token(), "no-es-la-actual", "nueva-clave-2"));
        assertEquals(400, change(ADMIN_PATH, login.token(), "vieja-clave-1", "corta"));
        assertEquals(204, change(ADMIN_PATH, login.token(), "vieja-clave-1", "nueva-clave-2"));

        assertNotNull(userService.login(EMAIL, "nueva-clave-2").token());
        assertThrows(ResponseStatusException.class, () -> userService.login(EMAIL, "vieja-clave-1"));
        assertThrows(ResponseStatusException.class, () -> refreshTokenService.refresh(login.refreshToken()));
    }

    @Test
    void cliente_cambiaLaClave_laNuevaEntraYLaViejaNo() throws Exception {
        insert("clients", "vieja-clave-1");
        var login = clientService.loginClient(EMAIL, "vieja-clave-1");

        assertEquals(204, change("/api/client/change-password", login.token(), "vieja-clave-1", "nueva-clave-2"));

        assertNotNull(clientService.loginClient(EMAIL, "nueva-clave-2").token());
        assertThrows(ResponseStatusException.class, () -> clientService.loginClient(EMAIL, "vieja-clave-1"));
        assertThrows(ResponseStatusException.class, () -> refreshTokenService.refresh(login.refreshToken()));
    }
}
