package com.apiproject.services.auth.mail;

import java.time.Duration;

/** Envia el enlace de restablecimiento. La implementacion la elige {@link MailConfig}. */
public interface PasswordResetMailer {
    void send(String to, String name, String link, Duration validity);

    /** Texto del correo (plano, sin HTML: lo leen bien todos los clientes de correo). */
    static String body(String name, String link, Duration validity) {
        String greeting = name == null || name.isBlank() ? "Hola," : "Hola " + name.trim() + ",";
        return greeting + "\n\n"
                + "Recibimos una solicitud para restablecer tu contrasena.\n"
                + "Abre este enlace para elegir una nueva (vence en " + validity.toMinutes() + " minutos y sirve una sola vez):\n\n"
                + link + "\n\n"
                + "Si no fuiste tu, ignora este correo: tu contrasena sigue igual.\n";
    }
}
