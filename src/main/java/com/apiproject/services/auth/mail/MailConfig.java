package com.apiproject.services.auth.mail;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.util.StringUtils;

import java.util.Properties;

/**
 * Elige como se mandan los correos de "olvide mi contrasena":
 * <ul>
 *   <li>Con {@code MAIL_HOST}: SMTP real (Gmail, Brevo, SES, Mailtrap...).</li>
 *   <li>Sin {@code MAIL_HOST}: no se envia nada. Solo se escribe en el log que hubo una
 *       solicitud y, si {@code PASSWORD_RESET_LOG_LINK=true} (solo en local), el enlace.</li>
 * </ul>
 * El JavaMailSender se arma aqui y no con spring.mail.* para que, sin SMTP, no exista el bean
 * (con host vacio el auto-config igual lo crearia y el envio fallaria).
 * El health check de mail esta apagado (management.health.mail.enabled=false): un SMTP caido
 * no debe tumbar /actuator/health ni el deploy.
 */
@Slf4j
@Configuration
public class MailConfig {

    @Bean
    public PasswordResetMailer passwordResetMailer(
            @Value("${app.mail.host:}") String host,
            @Value("${app.mail.port:587}") int port,
            @Value("${app.mail.username:}") String username,
            @Value("${app.mail.password:}") String password,
            @Value("${app.mail.starttls:true}") boolean starttls,
            @Value("${app.mail.from:no-reply@localhost}") String from,
            @Value("${app.password-reset.log-link:false}") boolean logLink) {

        if (!StringUtils.hasText(host)) {
            log.warn("MAIL_HOST no configurado: los correos de restablecimiento NO se envian{}",
                    logLink ? " (el enlace se escribe en el log: PASSWORD_RESET_LOG_LINK=true)" : "");
            return (to, name, link, validity) -> {
                if (logLink) {
                    log.info("[DEV] Enlace de restablecimiento para {}: {}", to, link);
                } else {
                    log.info("Solicitud de restablecimiento para {} (sin SMTP: no se envio el correo)", to);
                }
            };
        }

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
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

        return (to, name, link, validity) -> {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to);
            message.setSubject("Restablece tu contrasena");
            message.setText(PasswordResetMailer.body(name, link, validity));
            sender.send(message);
        };
    }
}
