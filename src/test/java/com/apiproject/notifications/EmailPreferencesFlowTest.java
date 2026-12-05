package com.apiproject.notifications;

import com.apiproject.DTOs.Client.EmailPreferencesDTO;
import com.apiproject.DTOs.Professional.HireDecisionDTO;
import com.apiproject.DTOs.Professional.HireDTO;
import com.apiproject.DTOs.Professional.HireRequestDTO;
import com.apiproject.DTOs.Professional.ProfessionalProfileRequestDTO;
import com.apiproject.enums.HireStatus;
import com.apiproject.services.auth.mail.BrandedMailer;
import com.apiproject.services.notification.EmailPreferencesService;
import com.apiproject.services.notification.EmailPreferencesService.Kind;
import com.apiproject.services.professional.ProfessionalProfileService;
import com.apiproject.services.professional.ServiceHireService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static com.apiproject.services.notification.EmailPreferencesService.ADMIN;
import static com.apiproject.services.notification.EmailPreferencesService.CLIENT;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** V31: preferencias de correo. Sin fila = todo prendido; apagar un tipo no apaga la notificacion en la app. */
@SpringBootTest
class EmailPreferencesFlowTest {

    private static final String PRO_EMAIL = "email-prefs-pro@test.local";
    private static final String CLIENT_EMAIL = "email-prefs-client@test.local";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private EmailPreferencesService prefs;
    @Autowired private ProfessionalProfileService profiles;
    @Autowired private ServiceHireService hires;
    @MockitoBean private BrandedMailer mailer;

    private long pro;
    private long client;
    private long profileId;

    @BeforeEach
    void seed() {
        cleanup();
        pro = jdbc.queryForObject("INSERT INTO users (full_name, email, password, email_verified, business_name, "
                + "latitude, longitude) VALUES ('Pedro Prefs', ?, 'x', TRUE, 'Pedro Prefs', -45, -130) RETURNING id",
                Long.class, PRO_EMAIL);
        client = jdbc.queryForObject("INSERT INTO clients (full_name, email, password, email_verified) "
                + "VALUES ('Ana Prefs', ?, 'x', TRUE) RETURNING id", Long.class, CLIENT_EMAIL);
        profileId = profiles.upsert(pro, new ProfessionalProfileRequestDTO("Pedro", "Tecnico de aires", null,
                "REFRIGERACION", List.of("aires"), 3, null, null, null, null, null, null)).profile().id();
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM email_preferences WHERE (account_type='ADMIN' AND account_id IN (SELECT id FROM users WHERE email=?))"
                + " OR (account_type='CLIENT' AND account_id IN (SELECT id FROM clients WHERE email=?))", PRO_EMAIL, CLIENT_EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", PRO_EMAIL);
        jdbc.update("DELETE FROM clients WHERE email = ?", CLIENT_EMAIL);
    }

    private HireDTO hire() {
        return hires.create(client, profileId, new HireRequestDTO(null, "Mi aire no enfria", null, null, null,
                LocalDateTime.now().plusDays(2), null));
    }

    @Test
    void sinFila_todoPrendido_yAdminSoloVeHires() {
        assertEquals(new EmailPreferencesDTO(true, true, true, true), prefs.get(CLIENT, client));
        assertEquals(new EmailPreferencesDTO(null, null, null, true), prefs.get(ADMIN, pro));
        assertTrue(prefs.wants(CLIENT, client, Kind.COUPONS));
    }

    @Test
    void putParcial_soloCambiaLoQueViene() {
        prefs.update(CLIENT, client, new EmailPreferencesDTO(null, false, null, null));
        EmailPreferencesDTO after = prefs.update(CLIENT, client, new EmailPreferencesDTO(false, null, null, null));

        assertEquals(new EmailPreferencesDTO(false, false, true, true), after);
        assertFalse(prefs.wants(CLIENT, client, Kind.COUPONS));
        assertTrue(prefs.wants(CLIENT, client, Kind.CANCELLATIONS));
        // el admin ignora los campos de cliente
        assertEquals(new EmailPreferencesDTO(null, null, null, false),
                prefs.update(ADMIN, pro, new EmailPreferencesDTO(false, false, false, false)));
    }

    @Test
    void adminConHiresApagado_noRecibeCorreo_peroSiNotificacion() {
        prefs.update(ADMIN, pro, new EmailPreferencesDTO(null, null, null, false));
        hire();

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE admin_id=? AND type='CONTRATACION_NUEVA'",
                Integer.class, pro));
        verify(mailer, after(500).never()).send(eq(PRO_EMAIL), any(), any());
    }

    @Test
    void clienteConHiresApagado_noRecibeCorreoDeAceptada() {
        prefs.update(CLIENT, client, new EmailPreferencesDTO(null, null, null, false));
        HireDTO h = hire();
        verify(mailer, timeout(5000)).send(eq(PRO_EMAIL), any(), any());

        hires.decide(pro, h.id(), HireStatus.ACCEPTED, new HireDecisionDTO(new BigDecimal("50000"), null));
        verify(mailer, after(500).never()).send(eq(CLIENT_EMAIL), any(), any());
    }
}
