package com.apiproject.events;

import com.apiproject.services.admin.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Notificaciones de compra, solo si la compra hizo commit (una compra revertida no avisa).
 * Corre en su propia transaccion y nunca relanza: un fallo aqui no puede convertir en 500
 * una compra que ya se guardo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PurchaseNotificationListener {

    private final NotificationService notificationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPurchaseCompleted(PurchaseCompletedEvent event) {
        try {
            notificationService.createFromPurchase(event);
        } catch (RuntimeException ex) {
            log.error("No se pudieron crear las notificaciones de la compra del cliente {}", event.clientId(), ex);
        }
    }
}
