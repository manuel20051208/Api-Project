package com.apiproject.services.auth.mail;

import java.time.Duration;

/** Envia el enlace "verifica tu correo". El contenido lo arma {@link MailConfig}. */
public interface EmailVerificationMailer {
    void send(String to, String name, String link, Duration validity);
}
