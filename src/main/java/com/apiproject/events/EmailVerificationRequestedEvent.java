package com.apiproject.events;

import java.time.Duration;

/**
 * Hay que mandar el codigo de verificacion cuando la transaccion haga commit.
 * code va en claro: no loguear este evento.
 */
public record EmailVerificationRequestedEvent(String email, String name, String code, Duration validity) {
    @Override
    public String toString() {
        return "EmailVerificationRequestedEvent[email=" + email + "]";
    }
}
