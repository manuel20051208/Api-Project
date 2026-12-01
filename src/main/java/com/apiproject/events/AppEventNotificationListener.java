package com.apiproject.events;

import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.client.UserClient;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.services.admin.NotificationService;
import com.apiproject.services.client.ClientNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.math.RoundingMode;

/**
 * Notificaciones en la app (admin y cliente) para cupones asignados, cancelaciones y resenas.
 * Solo despues del commit, en su propia transaccion y sin relanzar: un fallo aqui nunca
 * deshace ni convierte en error la operacion que lo disparo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppEventNotificationListener {

    private final NotificationService notificationService;
    private final ClientNotificationService clientNotificationService;
    private final ClientRepository clientRepository;
    private final UserRepository userRepository;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onCouponAssigned(AppEvents.CouponAssigned event) {
        try {
            String message = "%s te envio el cupon %s (%s%% de descuento en %s), vence el %s".formatted(
                    store(event.storeName()), event.code(), event.discount().stripTrailingZeros().toPlainString(),
                    event.kind().equals("producto") ? "productos" : event.kind(),
                    event.dateLimit().toLocalDate().format(NotificationService.DAY_FORMAT));
            event.clientIds().stream().distinct().forEach(clientId ->
                    clientNotificationService.notify(clientId, ClientNotificationService.CUPON_ASIGNADO, message));
        } catch (RuntimeException ex) {
            log.error("No se pudieron crear las notificaciones del cupon {}", event.code(), ex);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onSaleCancelled(AppEvents.SaleCancelled event) {
        try {
            String what = (event.fullyCancelled() ? "" : "parcialmente ") + "la compra #" + event.saleId()
                    + (event.secondHand() ? " (segunda mano)" : "");
            String refund = event.refundedNow().setScale(2, RoundingMode.HALF_UP).toPlainString();
            if (event.cancelledByAdmin()) {
                if (event.clientId() != null) {
                    String storeName = event.adminId() == null ? null
                            : userRepository.findById(event.adminId()).map(UserAdmin::getBusinessName).orElse(null);
                    clientNotificationService.notify(event.clientId(), ClientNotificationService.VENTA_CANCELADA,
                            "%s cancelo %s. Reembolso: $%s".formatted(store(storeName), what, refund));
                }
            } else if (event.adminId() != null) {
                String clientName = event.clientId() == null ? "Un cliente"
                        : clientRepository.findById(event.clientId()).map(UserClient::getFullName).orElse("Un cliente");
                notificationService.notifyAdmin(event.adminId(), NotificationService.VENTA_CANCELADA,
                        "%s cancelo %s. Reembolso: $%s".formatted(clientName, what, refund));
            }
        } catch (RuntimeException ex) {
            log.error("No se pudo crear la notificacion de la cancelacion de la venta {}", event.saleId(), ex);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onReviewCreated(AppEvents.ReviewCreated event) {
        try {
            String clientName = clientRepository.findById(event.clientId())
                    .map(UserClient::getFullName).orElse("Un cliente");
            notificationService.notifyAdmin(event.adminId(), NotificationService.RESENA_NUEVA,
                    "%s dejo una resena de %d estrella(s) en %s".formatted(clientName, event.stars(), event.productName()));
        } catch (RuntimeException ex) {
            log.error("No se pudo crear la notificacion de la resena del producto {}", event.productId(), ex);
        }
    }

    private static String store(String storeName) {
        return StringUtils.hasText(storeName) ? "La tienda " + storeName.trim() : "Una tienda";
    }
}
