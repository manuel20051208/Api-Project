package com.apiproject.services.auth.mail;

import java.time.Duration;

/** Envia el codigo "verifica tu correo". El contenido lo arma {@link MailConfig}. */
public interface EmailVerificationMailer {
    void send(String to, String name, String code, Duration validity);
}
