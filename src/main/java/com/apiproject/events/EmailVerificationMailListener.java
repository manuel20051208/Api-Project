package com.apiproject.events;

import com.apiproject.services.auth.mail.EmailVerificationMailer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Manda el correo de verificacion solo si la cuenta/token quedaron guardados (AFTER_COMMIT) y
 * en otro hilo (@Async): registro y reenvio no esperan al SMTP. Nunca relanza: un SMTP caido
 * solo deja el error en el log (el usuario puede pedir reenvio).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailVerificationMailListener {

    private final EmailVerificationMailer mailer;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onVerificationRequested(EmailVerificationRequestedEvent event) {
        try {
            mailer.send(event.email(), event.name(), event.link(), event.validity());
        } catch (RuntimeException ex) {
            log.error("No se pudo enviar el correo de verificacion a {}", event.email(), ex);
        }
    }
}
