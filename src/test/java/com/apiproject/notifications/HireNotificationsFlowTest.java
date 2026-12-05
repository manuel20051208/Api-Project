package com.apiproject.notifications;

import com.apiproject.DTOs.Professional.HireDecisionDTO;
import com.apiproject.DTOs.Professional.HireDTO;
import com.apiproject.DTOs.Professional.HireRequestDTO;
import com.apiproject.DTOs.Professional.HireReviewRequestDTO;
import com.apiproject.DTOs.Professional.ProfessionalProfileRequestDTO;
import com.apiproject.enums.HireStatus;
import com.apiproject.services.auth.mail.BrandedMailer;
import com.apiproject.services.auth.mail.MailTemplates;
import com.apiproject.services.professional.ProfessionalProfileService;
import com.apiproject.services.professional.ServiceHireService;
import com.apiproject.services.professional.ServiceHireService.Party;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * V28/V29: notificaciones (y correos) de contrataciones. El profesional es un ADMIN: sus avisos van a
 * notifications (/api/notification); los del cliente a client_notifications. Sin @Transactional: los
 * listeners corren despues del commit, asi que los datos se guardan de verdad y se borran al final.
 */
@SpringBootTest
class HireNotificationsFlowTest {

    private static final String PRO_EMAIL = "hire-notif-pro@test.local";
    private static final String CLIENT_EMAIL = "hire-notif-client@test.local";

    @Autowired private JdbcTemplate jdbc;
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
                + "latitude, longitude) VALUES ('Pedro Tecnico', ?, 'x', TRUE, 'Pedro Aires', -45, -130) RETURNING id",
                Long.class, PRO_EMAIL);
        client = jdbc.queryForObject("INSERT INTO clients (full_name, email, password, email_verified) "
                + "VALUES ('Ana Cliente', ?, 'x', TRUE) RETURNING id", Long.class, CLIENT_EMAIL);
        profileId = profiles.upsert(pro, new ProfessionalProfileRequestDTO("Pedro", "Tecnico de aires", null,
                "REFRIGERACION", List.of("aires"), 3, null, null, null, null, null, null)).profile().id();
    }

    @AfterEach
    void cleanup() {
        // cascade: perfil, contrataciones, resenas y notificaciones (del admin y del cliente)
        jdbc.update("DELETE FROM users WHERE email = ?", PRO_EMAIL);
        jdbc.update("DELETE FROM clients WHERE email = ?", CLIENT_EMAIL);
    }

    private List<String> messages(long clientId, String type) {
        return jdbc.queryForList("SELECT message FROM client_notifications WHERE client_id = ? AND type = ?",
                String.class, clientId, type);
    }

    private List<String> adminMessages(long adminId, String type) {
        return jdbc.queryForList("SELECT message FROM notifications WHERE admin_id = ? AND type = ?",
                String.class, adminId, type);
    }

    private HireDTO hire() {
        return hires.create(client, profileId, new HireRequestDTO(null, "Mi aire no enfria", null, null, null,
                LocalDateTime.now().plusDays(2), null));
    }

    @Test
    void solicitudNueva_avisaAlProfesional_conCorreo() {
        hire();

        assertEquals(1, adminMessages(pro, "CONTRATACION_NUEVA").size());
        assertTrue(adminMessages(pro, "CONTRATACION_NUEVA").getFirst().startsWith("Ana Cliente quiere contratarte"));
        assertTrue(messages(client, "CONTRATACION_NUEVA").isEmpty());
        ArgumentCaptor<MailTemplates.Content> content = ArgumentCaptor.forClass(MailTemplates.Content.class);
        verify(mailer, timeout(5000)).send(eq(PRO_EMAIL), contains("solicitud"), content.capture());
        assertTrue(content.getValue().rows().stream().anyMatch(r -> r.value().contains("Mi aire no enfria")));
    }

    @Test
    void aceptarYCompletarYResenar_avisanALaParteCorrecta() {
        HireDTO h = hire();
        hires.decide(pro, h.id(), HireStatus.ACCEPTED, new HireDecisionDTO(new BigDecimal("80000"), "Llevo repuestos"));
        assertTrue(messages(client, "CONTRATACION_ACEPTADA").getFirst().contains("80000.00"));
        verify(mailer, timeout(5000)).send(eq(CLIENT_EMAIL), contains("acepto"), any());

        hires.complete(pro, h.id());
        assertEquals(1, messages(client, "CONTRATACION_COMPLETADA").size());

        hires.review(client, h.id(), new HireReviewRequestDTO(5, "Excelente"));
        assertTrue(adminMessages(pro, "RESENA_RECIBIDA").getFirst().contains("5 estrella"));
    }

    @Test
    void rechazar_avisaAlCliente_sinCorreo() {
        HireDTO h = hire();
        verify(mailer, timeout(5000)).send(eq(PRO_EMAIL), any(), any());
        hires.decide(pro, h.id(), HireStatus.REJECTED, new HireDecisionDTO(null, "No tengo agenda"));

        assertTrue(messages(client, "CONTRATACION_RECHAZADA").getFirst().endsWith("Nota: No tengo agenda"));
        verify(mailer, after(300).never()).send(eq(CLIENT_EMAIL), any(), any());
    }

    @Test
    void cancelar_avisaSoloALaOtraParte() {
        HireDTO byClient = hire();
        hires.cancel(Party.client(client), byClient.id(), null);
        assertEquals(1, adminMessages(pro, "CONTRATACION_CANCELADA").size());
        assertTrue(messages(client, "CONTRATACION_CANCELADA").isEmpty());

        HireDTO byPro = hire();
        hires.cancel(Party.admin(pro), byPro.id(), null);
        assertEquals(1, messages(client, "CONTRATACION_CANCELADA").size());
        assertEquals(1, adminMessages(pro, "CONTRATACION_CANCELADA").size());
        assertTrue(messages(client, "CONTRATACION_CANCELADA").getFirst().startsWith("Pedro cancelo"));
    }
}
