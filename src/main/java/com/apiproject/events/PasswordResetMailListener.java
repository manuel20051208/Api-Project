package com.apiproject.events;

import com.apiproject.services.auth.mail.PasswordResetMailer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Manda el correo de restablecimiento solo si el token quedo guardado (AFTER_COMMIT) y en
 * otro hilo (@Async): la respuesta de /forgot-password no espera al SMTP, asi que tarda lo
 * mismo exista o no la cuenta (no se puede adivinar que correos estan registrados por tiempo).
 * Nunca relanza: un SMTP caido solo deja el error en el log.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordResetMailListener {

    private final PasswordResetMailer mailer;

    // Mandamos el codigo solo cuando el token ya quedo guardado.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onResetRequested(PasswordResetRequestedEvent event) {
        try {
            mailer.send(event.email(), event.name(), event.code(), event.validity());
        } catch (RuntimeException ex) {
            log.error("No se pudo enviar el correo de restablecimiento a {}", event.email(), ex);
        }
    }
}
