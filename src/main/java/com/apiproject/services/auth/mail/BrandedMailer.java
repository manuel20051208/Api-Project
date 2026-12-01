package com.apiproject.services.auth.mail;

/**
 * Envia un correo de marca (HTML + texto plano). La implementacion la arma {@link MailConfig}:
 * SMTP real con MAIL_HOST, o solo log sin el. Puede lanzar excepcion si el SMTP falla: los
 * listeners que la usan la capturan.
 */
public interface BrandedMailer {
    void send(String to, String subject, MailTemplates.Content content);
}
