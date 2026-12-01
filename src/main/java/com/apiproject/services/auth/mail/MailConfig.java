package com.apiproject.services.auth.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;

/**
 * Elige como se mandan los correos (cuenta y avisos):
 * <ul>
 *   <li>Con {@code MAIL_HOST}: SMTP real (Gmail, Brevo, SES, Mailtrap...), HTML de marca + texto plano.</li>
 *   <li>Sin {@code MAIL_HOST}: no se envia nada. Solo se escribe en el log que hubo un envio y,
 *       si {@code PASSWORD_RESET_LOG_LINK=true} (solo en local), el enlace del boton.</li>
 * </ul>
 * Marca: {@code MAIL_BRAND_NAME} (default BizAdmin), {@code MAIL_BRAND_COLOR} (#rrggbb) y la URL
 * del front al pie. El JavaMailSender se arma aqui y no con spring.mail.* para que, sin SMTP, no
 * exista el bean. El health check de mail esta apagado: un SMTP caido no tumba el deploy.
 */
@Slf4j
@Configuration
public class MailConfig {

    @Bean
    public MailTemplates.Brand mailBrand(
            @Value("${app.mail.brand-name:BizAdmin}") String name,
            @Value("${app.mail.brand-color:#111827}") String color,
            @Value("${cors.allowed-origin:}") String siteUrl) {
        return new MailTemplates.Brand(name, color, StringUtils.hasText(siteUrl) ? siteUrl : null);
    }

    @Bean
    public BrandedMailer brandedMailer(
            MailTemplates.Brand brand,
            @Value("${app.mail.host:}") String host,
            @Value("${app.mail.port:587}") int port,
            @Value("${app.mail.username:}") String username,
            @Value("${app.mail.password:}") String password,
            @Value("${app.mail.starttls:true}") boolean starttls,
            @Value("${app.mail.from:no-reply@localhost}") String from,
            @Value("${app.password-reset.log-link:false}") boolean logLink) {

        if (!StringUtils.hasText(host)) {
            log.warn("MAIL_HOST no configurado: los correos NO se envian{}",
                    logLink ? " (los enlaces se escriben en el log: PASSWORD_RESET_LOG_LINK=true)" : "");
            return (to, subject, content) -> {
                if (logLink && content.buttonUrl() != null) {
                    log.info("[DEV] '{}' para {}: {}", subject, to, content.buttonUrl());
                } else {
                    log.info("'{}' para {} (sin SMTP: no se envio el correo)", subject, to);
                }
            };
        }

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        if (StringUtils.hasText(username)) {
            sender.setUsername(username);
            sender.setPassword(password);
        }
        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", String.valueOf(StringUtils.hasText(username)));
        props.put("mail.smtp.starttls.enable", String.valueOf(starttls));
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");

        return (to, subject, content) -> {
            MimeMessage message = sender.createMimeMessage();
            try {
                // multipart: texto plano + HTML (el cliente de correo elige)
                MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
                helper.setFrom(from, brand.name());
                helper.setTo(to);
                helper.setSubject(subject);
                helper.setText(MailTemplates.text(brand, content), MailTemplates.html(brand, content));
            } catch (MessagingException | java.io.UnsupportedEncodingException e) {
                throw new MailPreparationException("No se pudo armar el correo", e);
            }
            sender.send(message);
        };
    }

    @Bean
    public PasswordResetMailer passwordResetMailer(BrandedMailer mailer) {
        return (to, name, link, validity) -> mailer.send(to, "Restablece tu contrasena", new MailTemplates.Content(
                "Usa este enlace para elegir una contrasena nueva.",
                "Restablece tu contrasena",
                name,
                List.of("Recibimos una solicitud para restablecer la contrasena de tu cuenta.",
                        "El enlace vence en " + minutes(validity) + " y sirve una sola vez."),
                List.of(),
                "Elegir contrasena nueva",
                link,
                "Si no fuiste tu, ignora este correo: tu contrasena sigue igual."));
    }

    @Bean
    public EmailVerificationMailer emailVerificationMailer(BrandedMailer mailer) {
        return (to, name, link, validity) -> mailer.send(to, "Verifica tu correo", new MailTemplates.Content(
                "Confirma tu correo para empezar a usar tu cuenta.",
                "Confirma tu correo",
                name,
                List.of("Gracias por registrarte. Confirma que este correo es tuyo para poder iniciar sesion.",
                        "El enlace vence en " + hours(validity) + " y sirve una sola vez."),
                List.of(),
                "Verificar correo",
                link,
                "Si no creaste una cuenta, ignora este correo."));
    }

    private static String minutes(Duration d) {
        return d.toMinutes() + " minutos";
    }

    private static String hours(Duration d) {
        long h = d.toHours();
        return h == 1 ? "1 hora" : h + " horas";
    }
}
