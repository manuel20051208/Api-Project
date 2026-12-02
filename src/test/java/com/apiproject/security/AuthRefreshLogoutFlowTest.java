package com.apiproject.security;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Flujo real (filtros + BD): login entrega refresh, /refresh rota, reusar un refresh viejo
 * cierra todas las sesiones y /logout corta el access token al instante.
 * @Transactional revierte las filas creadas al final.
 */
@SpringBootTest
@Transactional
class AuthRefreshLogoutFlowTest {

    private static final String EMAIL = "auth-flow@test.local";
    private static final String PASSWORD = "secreta123";

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
        jdbc.update("INSERT INTO clients (full_name, email, password, email_verified) VALUES ('Auth Flow', ?, ?, TRUE)",
                EMAIL, passwordEncoder.encode(PASSWORD));
    }

    private JsonNode login() throws Exception {
        MvcResult result = mvc.perform(post("/api/client/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andReturn();
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult refresh(String refreshToken) throws Exception {
        return mvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andReturn();
    }

    private int getFavorites(String accessToken) throws Exception {
        return mvc.perform(get("/api/favorites/my/ids").header("Authorization", "Bearer " + accessToken))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void login_entregaRefresh_yRefreshRotaElToken() throws Exception {
        JsonNode session = login();
        String refresh1 = session.get("refreshToken").asString();
        assertFalse(refresh1.isBlank());

        MvcResult rotated = refresh(refresh1);
        assertEquals(200, rotated.getResponse().getStatus());
        JsonNode body = objectMapper.readTree(rotated.getResponse().getContentAsString());
        String refresh2 = body.get("refreshToken").asString();
        assertNotEquals(refresh1, refresh2, "el refresh se rota en cada uso");
        assertEquals("CLIENT", body.get("accountType").asString());
        assertEquals(200, getFavorites(body.get("token").asString()), "el access token nuevo sirve");

        // en la BD solo vive el hash, nunca el valor
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM refresh_tokens WHERE token_hash = ?", Integer.class, refresh2));
    }

    @Test
    void reusarRefreshYaRotado_401_yCierraTodasLasSesiones() throws Exception {
        String refresh1 = login().get("refreshToken").asString();
        String refresh2 = objectMapper.readTree(refresh(refresh1).getResponse().getContentAsString())
                .get("refreshToken").asString();

        assertEquals(401, refresh(refresh1).getResponse().getStatus(), "reuso detectado");
        assertEquals(401, refresh(refresh2).getResponse().getStatus(), "el reuso revoca tambien el vigente");
    }

    @Test
    void logout_cortaElAccessTokenYElRefresh() throws Exception {
        JsonNode session = login();
        String access = session.get("token").asString();
        String refreshToken = session.get("refreshToken").asString();
        assertEquals(200, getFavorites(access));

        int status = mvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(204, status);

        assertEquals(401, getFavorites(access), "el JWT queda revocado aunque no haya expirado");
        assertEquals(401, refresh(refreshToken).getResponse().getStatus());
    }

    @Test
    void logout_conAccessVencidoOSinEl_igualRevocaElRefresh() throws Exception {
        String refreshToken = login().get("refreshToken").asString();

        int status = mvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer token.vencido.invalido")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(204, status);
        assertEquals(401, refresh(refreshToken).getResponse().getStatus(), "el refresh quedo revocado");

        // sin header ni body, o con un refresh desconocido: igual 204 (idempotente)
        assertEquals(204, mvc.perform(post("/api/auth/logout")).andReturn().getResponse().getStatus());
        assertEquals(204, mvc.perform(post("/api/auth/logout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"no-existe\"}")).andReturn().getResponse().getStatus());
    }

    @Test
    void refreshInventado_401() throws Exception {
        assertEquals(401, refresh("no-existe").getResponse().getStatus());
        assertEquals(401, mvc.perform(post("/api/auth/refresh")).andReturn().getResponse().getStatus());
    }
}
