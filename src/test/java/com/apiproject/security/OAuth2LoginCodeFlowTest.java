package com.apiproject.security;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * V19: el login con Google redirige con ?code= y el front lo canjea (una vez, antes de 60 s)
 * en /api/auth/oauth2/exchange por token + refreshToken. @Transactional revierte las filas.
 */
@SpringBootTest
@Transactional
class OAuth2LoginCodeFlowTest {

    private static final String EMAIL = "oauth2-code@test.local";

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private OAuth2SuccessHandler successHandler;
    @PersistenceContext private EntityManager entityManager;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    /** Simula la vuelta de Google y devuelve los query params de la redireccion al front. */
    private Map<String, List<String>> googleLogin(String registrationId) throws Exception {
        DefaultOAuth2User user = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("OAUTH2_USER")),
                Map.of("sub", "123", "email", EMAIL, "name", "Cliente Google"),
                "sub");
        OAuth2AuthenticationToken auth = new OAuth2AuthenticationToken(user, user.getAuthorities(), registrationId);
        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response, auth);
        assertNotNull(response.getRedirectedUrl());
        return UriComponentsBuilder.fromUriString(response.getRedirectedUrl()).build().getQueryParams();
    }

    private MvcResult exchange(String code) throws Exception {
        return mvc.perform(post("/api/auth/oauth2/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andReturn();
    }

    @Test
    void cliente_canjeaElCodigo_unaSolaVez_yLaSesionSirve() throws Exception {
        Map<String, List<String>> params = googleLogin("google-client");
        String code = params.get("code").getFirst();
        assertFalse(params.containsKey("token"), "el access token ya no viaja en la URL");
        assertFalse(params.containsKey("refreshToken"), "el refresh token no viaja en la URL");

        MvcResult result = exchange(code);
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        JsonNode session = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals("CLIENT", session.get("accountType").asString());
        assertFalse(session.get("refreshToken").asString().isBlank());

        // el access token entregado funciona y el refresh rota
        int status = mvc.perform(get("/api/favorites/my/ids")
                        .header("Authorization", "Bearer " + session.get("token").asString()))
                .andReturn().getResponse().getStatus();
        assertEquals(200, status);
        int refreshStatus = mvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + session.get("refreshToken").asString() + "\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(200, refreshStatus);

        // segundo canje del mismo codigo
        assertEquals(401, exchange(code).getResponse().getStatus());
    }

    @Test
    void admin_recibeSesionDeAdmin() throws Exception {
        String code = googleLogin("google-admin").get("code").getFirst();

        MvcResult result = exchange(code);
        assertEquals(200, result.getResponse().getStatus());
        assertEquals("ADMIN", objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accountType").asString());
    }

    @Test
    void codigoVencido_vacio_oInventado_dan401() throws Exception {
        String code = googleLogin("google-client").get("code").getFirst();
        // hora de la JVM (la del servicio), no NOW() de Postgres: pueden estar en zonas distintas
        jdbc.update("UPDATE oauth2_login_codes SET expires_at = ?", LocalDateTime.now().minusSeconds(1));
        entityManager.clear(); // si no, Hibernate devuelve la entidad ya cargada con el vencimiento viejo

        assertEquals(401, exchange(code).getResponse().getStatus());
        assertEquals(401, exchange("").getResponse().getStatus());
        assertEquals(401, exchange("no-existe").getResponse().getStatus());
    }
}
