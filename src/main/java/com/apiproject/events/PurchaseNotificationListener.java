package com.apiproject.events;

import com.apiproject.services.admin.NotificationService;
import com.apiproject.services.client.ClientNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Notificaciones de compra, solo si la compra hizo commit (una compra revertida no avisa):
 * a cada tienda (venta nueva, cliente nuevo, stock bajo) y al cliente (compra confirmada).
 * Corre en su propia transaccion y nunca relanza: un fallo aqui no puede convertir en 500
 * una compra que ya se guardo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PurchaseNotificationListener {

    private final NotificationService notificationService;
    private final ClientNotificationService clientNotificationService;

    // Avisamos a tiendas y cliente despues de confirmar la compra.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPurchaseCompleted(PurchaseCompletedEvent event) {
        try {
            notificationService.createFromPurchase(event);
        } catch (RuntimeException ex) {
            log.error("No se pudieron crear las notificaciones de la compra del cliente {}", event.clientId(), ex);
        }
        try {
            int units = event.lines().stream().mapToInt(PurchaseCompletedEvent.Line::quantity).sum();
            BigDecimal total = event.lines().stream().map(PurchaseCompletedEvent.Line::chargedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            clientNotificationService.notify(event.clientId(), ClientNotificationService.COMPRA_CONFIRMADA,
                    "Tu compra%s fue confirmada: %d unidad(es) por $%s"
                            .formatted(event.secondHand() ? " de segunda mano" : "", units, total.toPlainString()));
        } catch (RuntimeException ex) {
            log.error("No se pudo crear la notificacion de compra para el cliente {}", event.clientId(), ex);
        }
    }
}
