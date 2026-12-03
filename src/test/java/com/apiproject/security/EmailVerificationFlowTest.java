package com.apiproject.security;

import com.apiproject.services.auth.EmailVerificationService;
import com.apiproject.services.auth.PasswordResetService;
import com.apiproject.services.auth.mail.EmailVerificationMailer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * V20: verificacion de email obligatoria. Sin @Transactional a proposito: el correo sale
 * AFTER_COMMIT + @Async, asi que los datos se guardan de verdad y se borran en @AfterEach.
 */
@SpringBootTest
class EmailVerificationFlowTest {

    private static final String EMAIL = "verify-flow@test.local";
    private static final String EMAIL_2 = "verify-flow-2@test.local";
    private static final String PASSWORD = "secreta123";

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private EmailVerificationService emailVerificationService;
    @Autowired private PasswordResetService passwordResetService;
    @MockitoBean private EmailVerificationMailer mailer;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    @AfterEach
    void cleanup() {
        for (String email : new String[]{EMAIL, EMAIL_2}) {
            for (String tokens : new String[]{"email_verification_tokens", "refresh_tokens", "password_reset_tokens"}) {
                jdbc.update("DELETE FROM " + tokens + " WHERE (account_type = 'CLIENT' AND user_id IN (SELECT id FROM clients WHERE email ILIKE ?))"
                        + " OR (account_type = 'ADMIN' AND user_id IN (SELECT id FROM users WHERE email ILIKE ?))", email, email);
            }
            jdbc.update("DELETE FROM clients WHERE email ILIKE ?", email);
            jdbc.update("DELETE FROM users WHERE email ILIKE ?", email);
        }
    }

    private MvcResult postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private int clientLogin(String email) throws Exception {
        return postJson("/api/client/login", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
                .getResponse().getStatus();
    }

    /** Espera el correo (sale en otro hilo) y saca el codigo de 6 digitos. */
    private String codeFromMail(String to) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, timeout(5000).atLeastOnce()).send(eq(to), any(), code.capture(), any(Duration.class));
        assertTrue(code.getValue().matches("\\d{6}"), code.getValue());
        return code.getValue();
    }

    private int verifyEmail(String email, String code) throws Exception {
        return postJson("/api/auth/verify-email", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}")
                .getResponse().getStatus();
    }

    /** Un codigo de 6 digitos distinto del real. */
    private static String wrong(String code) {
        return String.format("%06d", (Integer.parseInt(code) + 1) % 1_000_000);
    }

    @Test
    void registroCliente_sinSesion_loginBloqueadoHastaVerificar() throws Exception {
        MvcResult reg = postJson("/api/client/register",
                "{\"fullName\":\"Cliente Verify\",\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\",\"address\":\"x\"}");
        assertEquals(200, reg.getResponse().getStatus(), reg.getResponse().getContentAsString());
        JsonNode body = objectMapper.readTree(reg.getResponse().getContentAsString());
        assertTrue(body.get("token").isNull(), "el registro ya no inicia sesion");
        assertTrue(body.get("refreshToken").isNull());

        assertEquals(403, clientLogin(EMAIL));
        assertEquals(401, postJson("/api/client/login",
                "{\"email\":\"" + EMAIL + "\",\"password\":\"mala-clave\"}").getResponse().getStatus(),
                "clave mala sigue siendo 401: el 403 solo sale con la contrasena correcta");

        String code = codeFromMail(EMAIL);
        // con espacios y mayusculas distintas en el correo tambien sirve
        assertEquals(204, verifyEmail(" VERIFY-FLOW@test.local ", code.substring(0, 3) + " " + code.substring(3)));
        assertEquals(200, clientLogin(EMAIL));
        // el mismo codigo no sirve dos veces
        assertEquals(400, verifyEmail(EMAIL, code));
    }

    @Test
    void registroAdmin_loginBloqueado_yReenvio() throws Exception {
        MvcResult reg = postJson("/api/user/register",
                "{\"fullName\":\"Admin Verify\",\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\",\"phone\":3001234567,\"businessName\":\"Tienda\"}");
        assertEquals(200, reg.getResponse().getStatus(), reg.getResponse().getContentAsString());
        assertEquals(403, postJson("/api/user/login", "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}")
                .getResponse().getStatus());

        // reenvio (mayusculas distintas) y con el enlace nuevo verifica
        clearInvocations(mailer);
        assertEquals(202, postJson("/api/auth/resend-verification", "{\"email\":\" VERIFY-FLOW@test.local \"}")
                .getResponse().getStatus());
        String code = codeFromMail(EMAIL);
        emailVerificationService.verify(EMAIL, code);
        assertEquals(200, postJson("/api/user/login", "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}")
                .getResponse().getStatus());

        // ya verificado: el reenvio responde igual pero no manda nada
        clearInvocations(mailer);
        assertEquals(202, postJson("/api/auth/resend-verification", "{\"email\":\"" + EMAIL + "\"}").getResponse().getStatus());
        verify(mailer, after(500).never()).send(any(), any(), any(), any());
    }

    @Test
    void enlaceVencido_oDeUnCorreoViejo_noVerifica() throws Exception {
        long id = jdbc.queryForObject("INSERT INTO clients (full_name, email, password) VALUES ('C', ?, ?) RETURNING id",
                Long.class, EMAIL, passwordEncoder.encode(PASSWORD));

        String vencido = emailVerificationService.sendVerification(id, "CLIENT", EMAIL, "C");
        jdbc.update("UPDATE email_verification_tokens SET expires_at = ? WHERE user_id = ?",
                LocalDateTime.now().minusSeconds(1), id);
        assertEquals(400, verifyEmail(EMAIL, vencido));

        String viejo = emailVerificationService.sendVerification(id, "CLIENT", EMAIL, "C");
        jdbc.update("UPDATE clients SET email = ? WHERE id = ?", EMAIL_2, id);
        assertEquals(400, verifyEmail(EMAIL_2, viejo));
        assertEquals(400, verifyEmail(EMAIL, viejo));
        assertEquals(400, verifyEmail(EMAIL_2, ""));
        assertEquals(400, verifyEmail(EMAIL_2, "12ab56"));
        assertFalse(jdbc.queryForObject("SELECT email_verified FROM clients WHERE id = ?", Boolean.class, id));
    }

    @Test
    void cambiarCorreo_exigeVerificarDeNuevo() throws Exception {
        jdbc.update("INSERT INTO clients (full_name, email, password, email_verified) VALUES ('C', ?, ?, TRUE)",
                EMAIL, passwordEncoder.encode(PASSWORD));
        MvcResult login = postJson("/api/client/login", "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}");
        String access = objectMapper.readTree(login.getResponse().getContentAsString()).get("token").asString();

        int status = mvc.perform(patch("/api/client/modify").header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + EMAIL_2 + "\"}"))
                .andReturn().getResponse().getStatus();
        assertEquals(200, status);

        assertEquals(403, clientLogin(EMAIL_2));
        emailVerificationService.verify(EMAIL_2, codeFromMail(EMAIL_2));
        assertEquals(200, clientLogin(EMAIL_2));
    }

    @Test
    void restablecerContrasena_tambienVerificaElCorreo() {
        long id = jdbc.queryForObject("INSERT INTO clients (full_name, email, password) VALUES ('C', ?, ?) RETURNING id",
                Long.class, EMAIL, passwordEncoder.encode(PASSWORD));

        var issued = passwordResetService.createResetCodes(EMAIL);
        passwordResetService.resetPassword(EMAIL, issued.getFirst().code(), "nueva-clave-9");

        assertTrue(jdbc.queryForObject("SELECT email_verified FROM clients WHERE id = ?", Boolean.class, id));
    }

    @Test
    void cincoFallos_matanElCodigo_yDiezEn24h_bloqueanLaCuenta() throws Exception {
        long id = jdbc.queryForObject("INSERT INTO clients (full_name, email, password) VALUES ('C', ?, ?) RETURNING id",
                Long.class, EMAIL, passwordEncoder.encode(PASSWORD));

        String primero = emailVerificationService.sendVerification(id, "CLIENT", EMAIL, "C");
        for (int i = 0; i < 5; i++) {
            assertEquals(400, verifyEmail(EMAIL, wrong(primero)));
        }
        assertEquals(400, verifyEmail(EMAIL, primero), "5 fallos: el codigo ya no sirve aunque sea el correcto");
        // un codigo mal escrito es error de formulario: no gasta intentos
        assertEquals(400, verifyEmail(EMAIL, "abc"));

        String segundo = emailVerificationService.sendVerification(id, "CLIENT", EMAIL, "C");
        assertEquals(400, verifyEmail(EMAIL, primero), "pedir otro invalida el anterior");
        for (int i = 0; i < 4; i++) {
            assertEquals(400, verifyEmail(EMAIL, wrong(segundo)));
        }
        // 10 fallos de la cuenta en 24 h: ni un codigo nuevo sirve hasta que pase el dia
        String tercero = emailVerificationService.sendVerification(id, "CLIENT", EMAIL, "C");
        assertEquals(400, verifyEmail(EMAIL, tercero));
        assertFalse(jdbc.queryForObject("SELECT email_verified FROM clients WHERE id = ?", Boolean.class, id));
    }
}
