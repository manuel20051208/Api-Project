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
import java.time.format.DateTimeFormatter;

/**
 * Notificaciones en la app (admin y cliente) para cupones asignados, cancelaciones, resenas y
 * contrataciones de profesionales.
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

    // Avisamos al cliente cuando le asignan un cupon, despues de guardar la asignacion.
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

    // Avisamos a la otra parte de la cancelacion una vez queda confirmada.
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

    // Avisamos a la tienda que recibio una resena nueva.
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

    /**
     * Contrataciones de profesionales: avisa a la otra parte de quien hizo el cambio.
     * CREATED y REVIEWED -> al profesional; ACCEPTED, REJECTED y COMPLETED -> a quien contrato;
     * CANCELLED -> a la parte que NO cancelo.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onHireChanged(AppEvents.HireChanged event) {
        try {
            String job = event.serviceTitle() != null ? "\"" + event.serviceTitle() + "\"" : "el trabajo #" + event.hireId();
            String pro = name(event.professionalName(), "El profesional");
            String client = name(event.clientName(), "Un cliente");
            String note = StringUtils.hasText(event.note()) ? ". Nota: " + event.note().trim() : "";
            switch (event.change()) {
                case AppEvents.HireChanged.CREATED -> notifyProfessional(event.professionalAdminId(),
                        NotificationService.CONTRATACION_NUEVA,
                        "%s quiere contratarte para %s".formatted(client, job)
                                + (event.scheduledFor() == null ? "" : " el " + event.scheduledFor().format(HIRE_DATE)));
                case AppEvents.HireChanged.ACCEPTED -> notifyClient(event.clientId(),
                        ClientNotificationService.CONTRATACION_ACEPTADA,
                        "%s acepto %s".formatted(pro, job)
                                + (event.agreedPrice() == null ? "" : ". Precio acordado: $"
                                + event.agreedPrice().setScale(2, RoundingMode.HALF_UP).toPlainString()) + note);
                case AppEvents.HireChanged.REJECTED -> notifyClient(event.clientId(),
                        ClientNotificationService.CONTRATACION_RECHAZADA,
                        "%s no puede tomar %s".formatted(pro, job) + note);
                case AppEvents.HireChanged.COMPLETED -> notifyClient(event.clientId(),
                        ClientNotificationService.CONTRATACION_COMPLETADA,
                        "%s marco %s como completado. Cuentanos como te fue con una resena".formatted(pro, job));
                case AppEvents.HireChanged.CANCELLED -> {
                    boolean byClient = "CLIENT".equals(event.cancelledBy());
                    String message = "%s cancelo %s".formatted(byClient ? client : pro, job) + note;
                    if (byClient) notifyProfessional(event.professionalAdminId(), NotificationService.CONTRATACION_CANCELADA, message);
                    else notifyClient(event.clientId(), ClientNotificationService.CONTRATACION_CANCELADA, message);
                }
                case AppEvents.HireChanged.REVIEWED -> notifyProfessional(event.professionalAdminId(),
                        NotificationService.RESENA_RECIBIDA,
                        "%s te dejo una resena de %d estrella(s) por %s".formatted(client,
                                event.rating() == null ? 0 : event.rating(), job));
                default -> log.warn("Cambio de contratacion desconocido: {}", event.change());
            }
        } catch (RuntimeException ex) {
            log.error("No se pudo crear la notificacion de la contratacion {}", event.hireId(), ex);
        }
    }

    private static final DateTimeFormatter HIRE_DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private void notifyClient(Long clientId, String type, String message) {
        if (clientId != null) {
            clientNotificationService.notify(clientId, type, message);
        }
    }

    /** V29: el profesional es la cuenta ADMIN del negocio; sus avisos van a /api/notification. */
    private void notifyProfessional(Long adminId, String type, String message) {
        if (adminId != null) {
            notificationService.notifyAdmin(adminId, type, message);
        }
    }

    private static String name(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private static String store(String storeName) {
        return StringUtils.hasText(storeName) ? "La tienda " + storeName.trim() : "Una tienda";
    }
}
