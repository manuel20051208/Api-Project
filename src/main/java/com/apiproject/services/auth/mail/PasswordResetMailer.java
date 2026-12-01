package com.apiproject.services.auth.mail;

import java.time.Duration;

/** Envia el enlace de restablecimiento. El contenido lo arma {@link MailConfig}. */
public interface PasswordResetMailer {
    void send(String to, String name, String link, Duration validity);
}
