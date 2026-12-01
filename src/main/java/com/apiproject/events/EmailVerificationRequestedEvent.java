package com.apiproject.events;

import java.time.Duration;

/**
 * Hay que mandar el enlace de verificacion cuando la transaccion haga commit.
 * link lleva el token en claro: no loguear este evento.
 */
public record EmailVerificationRequestedEvent(String email, String name, String link, Duration validity) {
    @Override
    public String toString() {
        return "EmailVerificationRequestedEvent[email=" + email + "]";
    }
}
