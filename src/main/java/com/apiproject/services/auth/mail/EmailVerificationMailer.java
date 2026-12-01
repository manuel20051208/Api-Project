package com.apiproject.services.auth.mail;

import java.time.Duration;

/** Envia el enlace "verifica tu correo". La implementacion la elige {@link MailConfig}. */
public interface EmailVerificationMailer {
    void send(String to, String name, String link, Duration validity);

    /** Texto del correo (plano, sin HTML). */
    static String body(String name, String link, Duration validity) {
        String greeting = name == null || name.isBlank() ? "Hola," : "Hola " + name.trim() + ",";
        return greeting + "\n\n"
                + "Confirma tu correo para poder iniciar sesion.\n"
                + "Abre este enlace (vence en " + validity.toHours() + " horas y sirve una sola vez):\n\n"
                + link + "\n\n"
                + "Si no creaste una cuenta, ignora este correo.\n";
    }
}
