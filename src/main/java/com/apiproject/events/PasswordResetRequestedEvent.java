package com.apiproject.events;

import java.time.Duration;

/**
 * Se publico un enlace de restablecimiento: hay que mandarlo por correo cuando la
 * transaccion haga commit. link lleva el token en claro: no loguear este evento.
 */
public record PasswordResetRequestedEvent(String email, String name, String link, Duration validity) {
    @Override
    public String toString() {
        return "PasswordResetRequestedEvent[email=" + email + "]";
    }
}
