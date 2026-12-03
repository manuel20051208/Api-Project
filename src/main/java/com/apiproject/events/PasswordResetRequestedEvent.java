package com.apiproject.events;

import java.time.Duration;

/**
 * Se emitio un codigo de restablecimiento: hay que mandarlo por correo cuando la
 * transaccion haga commit. code va en claro: no loguear este evento.
 */
public record PasswordResetRequestedEvent(String email, String name, String code, Duration validity) {
    @Override
    public String toString() {
        return "PasswordResetRequestedEvent[email=" + email + "]";
    }
}
