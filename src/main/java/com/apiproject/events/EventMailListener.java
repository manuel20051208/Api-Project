package com.apiproject.events;

import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.client.UserClient;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.services.admin.NotificationService;
import com.apiproject.services.auth.mail.BrandedMailer;
import com.apiproject.services.auth.mail.MailTemplates;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Correos al cliente por eventos: compra confirmada, cupon recibido y compra cancelada por la
 * tienda. Despues del commit y en otro hilo (@Async): la operacion no espera al SMTP. Nunca
 * relanza: un SMTP caido solo deja el error en el log (la notificacion en la app igual queda).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventMailListener {

    private final BrandedMailer mailer;
    private final MailTemplates.Brand brand;
    private final ClientRepository clientRepository;
    private final UserRepository userRepository;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPurchaseCompleted(PurchaseCompletedEvent event) {
        clientRepository.findById(event.clientId()).ifPresent(client -> safeSend(client, "Tu compra fue confirmada", () -> {
            List<MailTemplates.Row> rows = new ArrayList<>();
            BigDecimal total = BigDecimal.ZERO;
            for (PurchaseCompletedEvent.Line line : event.lines()) {
                rows.add(new MailTemplates.Row(line.productName() + " x" + line.quantity(), money(line.chargedAmount())));
                total = total.add(line.chargedAmount());
            }
            rows.add(new MailTemplates.Row("Total pagado", money(total)));
            return new MailTemplates.Content(
                    "Recibimos tu compra por " + money(total) + ".",
                    "Gracias por tu compra",
                    client.getFullName(),
                    List.of("Tu compra" + (event.secondHand() ? " de segunda mano" : "") + " quedo registrada. Este es el resumen:"),
                    rows,
                    "Ver mis compras",
                    portalUrl(),
                    "Puedes cancelarla desde tu historial durante las primeras 24 horas.");
        }));
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCouponAssigned(AppEvents.CouponAssigned event) {
        String store = StringUtils.hasText(event.storeName()) ? event.storeName().trim() : "Una tienda";
        String discount = event.discount().stripTrailingZeros().toPlainString() + "%";
        String expires = event.dateLimit().toLocalDate().format(NotificationService.DAY_FORMAT);
        for (UserClient client : clientRepository.findAllById(event.clientIds().stream().distinct().toList())) {
            safeSend(client, "Tienes un cupon de " + discount + " de descuento", () -> new MailTemplates.Content(
                    store + " te envio un cupon de " + discount + ".",
                    "Te enviaron un cupon",
                    client.getFullName(),
                    List.of(store + " te envio un cupon de descuento. Usalo al pagar escribiendo el codigo."),
                    List.of(new MailTemplates.Row("Codigo", event.code()),
                            new MailTemplates.Row("Descuento", discount + " en " + ("producto".equals(event.kind()) ? "productos" : event.kind())),
                            new MailTemplates.Row("Vence", expires),
                            new MailTemplates.Row("Tienda", store)),
                    "Ir a la tienda",
                    portalUrl(),
                    null));
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSaleCancelled(AppEvents.SaleCancelled event) {
        if (!event.cancelledByAdmin() || event.clientId() == null) {
            return; // si cancelo el cliente, ya lo sabe
        }
        String store = event.adminId() == null ? null
                : userRepository.findById(event.adminId()).map(UserAdmin::getBusinessName).orElse(null);
        String storeName = StringUtils.hasText(store) ? store.trim() : "La tienda";
        clientRepository.findById(event.clientId()).ifPresent(client -> safeSend(client,
                "Tu compra #" + event.saleId() + " fue cancelada", () -> new MailTemplates.Content(
                        storeName + " cancelo tu compra #" + event.saleId() + ".",
                        event.fullyCancelled() ? "Tu compra fue cancelada" : "Parte de tu compra fue cancelada",
                        client.getFullName(),
                        List.of(storeName + (event.fullyCancelled() ? " cancelo tu compra." : " cancelo parte de tu compra.")),
                        List.of(new MailTemplates.Row("Compra", "#" + event.saleId() + (event.secondHand() ? " (segunda mano)" : "")),
                                new MailTemplates.Row("Productos cancelados", String.valueOf(event.itemsCancelled())),
                                new MailTemplates.Row("Reembolso", money(event.refundedNow()))),
                        "Ver mis compras",
                        portalUrl(),
                        "Si tienes dudas, contacta directamente a la tienda.")));
    }

    // ================= Helpers =================

    private interface ContentSupplier {
        MailTemplates.Content get();
    }

    private void safeSend(UserClient client, String subject, ContentSupplier content) {
        if (!StringUtils.hasText(client.getEmail()) || !client.isEmailVerified()) {
            return; // solo a correos verificados
        }
        try {
            mailer.send(client.getEmail(), subject, content.get());
        } catch (RuntimeException ex) {
            log.error("No se pudo enviar '{}' al cliente {}", subject, client.getId(), ex);
        }
    }

    private String portalUrl() {
        return brand.siteUrl() == null ? null : brand.siteUrl() + "/portal";
    }

    private static String money(BigDecimal amount) {
        return "$" + (amount == null ? BigDecimal.ZERO : amount).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
