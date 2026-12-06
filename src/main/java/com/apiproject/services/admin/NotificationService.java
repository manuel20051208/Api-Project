package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.NotificationResponseDTO;
import com.apiproject.entities.admin.Notification;
import com.apiproject.events.PurchaseCompletedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.apiproject.repositories.projection.ExpiringCouponProjection;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Notificaciones del admin (venta nueva, stock bajo, cliente nuevo, cupon por vencer...). Se guardan en la
 * tabla de notificaciones para el historial y ademas se mandan en vivo por SSE al panel del admin.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    public static final String VENTA_NUEVA = "VENTA_NUEVA";
    public static final String STOCK_BAJO = "STOCK_BAJO";
    public static final String CLIENTE_NUEVO = "CLIENTE_NUEVO";
    public static final String RESENA_NUEVA = "RESENA_NUEVA";
    public static final String VENTA_CANCELADA = "VENTA_CANCELADA";
    public static final String CUPON_POR_VENCER = "CUPON_POR_VENCER";
    /** Contrataciones del perfil de servicios del negocio (V29). */
    public static final String CONTRATACION_NUEVA = "CONTRATACION_NUEVA";
    public static final String CONTRATACION_CANCELADA = "CONTRATACION_CANCELADA";
    public static final String RESENA_RECIBIDA = "RESENA_RECIBIDA";
    /** Dias de anticipacion del aviso de cupon por vencer. */
    public static final int COUPON_EXPIRY_NOTICE_DAYS = 3;

    /** Avisa cuando el stock CRUZA este umbral (no en cada venta posterior). */
    public static final int LOW_STOCK_THRESHOLD = 5;
    static final int MAX_LIMIT = 100;
    public static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final NotificationRepository notificationRepository;
    private final NotificationStreamHub notificationStreamHub;

    // ================= Escritura (desde la compra) =================

    /**
     * Crea las notificaciones de una compra ya confirmada y las empuja por SSE cuando esta
     * transaccion hace commit. Una por tienda: VENTA_NUEVA y, si aplica, CLIENTE_NUEVO;
     * STOCK_BAJO por cada producto que cruzo el umbral.
     */
    @Transactional
    public List<Notification> createFromPurchase(PurchaseCompletedEvent event) {
        // Una compra puede tener productos de varias tiendas: agrupamos las lineas por admin
        Map<Long, List<PurchaseCompletedEvent.Line>> linesByAdmin = new LinkedHashMap<>();
        event.lines().forEach(line -> linesByAdmin.computeIfAbsent(line.adminId(), id -> new ArrayList<>()).add(line));

        LocalDateTime now = LocalDateTime.now();
        String kind = event.secondHand() ? " de segunda mano" : "";
        List<Notification> created = new ArrayList<>();

        linesByAdmin.forEach((adminId, lines) -> {
            int units = lines.stream().mapToInt(PurchaseCompletedEvent.Line::quantity).sum();
            BigDecimal total = lines.stream().map(PurchaseCompletedEvent.Line::chargedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            created.add(build(adminId, VENTA_NUEVA, "Nueva venta%s: %s compro %d unidad(es) por $%s"
                    .formatted(kind, event.clientName(), units, total.toPlainString()), now));

            // Si nunca le habia comprado a esta tienda antes de esta compra, es cliente nuevo
            if (!notificationRepository.clientBoughtBefore(event.clientId(), adminId, event.purchasedAt())) {
                created.add(build(adminId, CLIENTE_NUEVO,
                        "Cliente nuevo: %s hizo su primera compra en tu tienda".formatted(event.clientName()), now));
            }

            for (PurchaseCompletedEvent.Line line : lines) {
                // Solo avisamos cuando el stock pasa de arriba del umbral a abajo, no en cada venta que siga bajando
                int before = line.stockAfter() + line.quantity();
                if (before > LOW_STOCK_THRESHOLD && line.stockAfter() <= LOW_STOCK_THRESHOLD) {
                    created.add(build(adminId, STOCK_BAJO, "Stock bajo%s: quedan %d de %s"
                            .formatted(kind, line.stockAfter(), line.productName()), now));
                }
            }
        });

        List<Notification> saved = notificationRepository.saveAll(created);
        pushAfterCommit(saved);
        return saved;
    }

    /** Una notificacion suelta para un admin (resena, cancelacion...). Se empuja tras el commit. */
    @Transactional
    public Notification notifyAdmin(Long adminId, String type, String message) {
        Notification saved = notificationRepository.save(build(adminId, type, message, LocalDateTime.now()));
        pushAfterCommit(List.of(saved));
        return saved;
    }

    /**
     * Aviso diario (9:00) de cupones que vencen en {@link #COUPON_EXPIRY_NOTICE_DAYS} dias.
     * Corre una vez al dia, asi que cada cupon avisa una sola vez.
     */
    @Scheduled(cron = "0 0 9 * * *")
    @Transactional
    public int notifyExpiringCoupons() {
        LocalDate day = LocalDate.now().plusDays(COUPON_EXPIRY_NOTICE_DAYS);
        LocalDateTime now = LocalDateTime.now();
        List<Notification> created = new ArrayList<>();
        for (ExpiringCouponProjection c : notificationRepository.findCouponsExpiringOn(day)) {
            created.add(build(c.getAdminId(), CUPON_POR_VENCER, "Tu cupon de %s %s vence el %s"
                    .formatted(c.getKind(), c.getCode(), c.getDateLimit().toLocalDate().format(DAY_FORMAT)), now));
        }
        List<Notification> saved = notificationRepository.saveAll(created);
        pushAfterCommit(saved);
        return saved.size();
    }

    // ================= Lectura / marcar (ADMIN) =================

    // Con sinceId trae las nuevas (para ponerse al dia al reconectar); sin el, las ultimas paginando hacia atras con beforeId
    @Transactional(readOnly = true)
    public List<NotificationResponseDTO> list(Long adminId, Long sinceId, Long beforeId, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_LIMIT);
        }
        List<Notification> rows = sinceId != null
                ? notificationRepository.findSince(adminId, sinceId, limit)
                : notificationRepository.findLatest(adminId, beforeId, limit);
        return rows.stream().map(NotificationResponseDTO::fromEntity).toList();
    }

    // Cuantas tiene sin leer, para el numerito de la campana
    @Transactional(readOnly = true)
    public long unreadCount(Long adminId) {
        return notificationRepository.countByAdminIdAndReadAtIsNull(adminId);
    }

    /** Idempotente; 404 si la notificacion no existe o es de otro admin. */
    @Transactional
    public void markRead(Long id, Long adminId) {
        // Si no actualizo nada puede ser porque ya estaba leida (ok) o porque no existe / es de otro admin (404)
        if (notificationRepository.markRead(id, adminId, LocalDateTime.now()) == 0
                && !notificationRepository.existsByIdAndAdminId(id, adminId)) {
            throw new ResourceNotFoundException("Notification not found: " + id);
        }
    }

    // Marca todas como leidas y devuelve cuantas cambio
    @Transactional
    public int markAllRead(Long adminId) {
        return notificationRepository.markAllRead(adminId, LocalDateTime.now());
    }

    // ================= Helpers =================

    // Arma la notificacion; el mensaje se corta a 500 caracteres porque es el tope de la columna
    private static Notification build(Long adminId, String type, String message, LocalDateTime now) {
        Notification n = new Notification();
        n.setAdminId(adminId);
        n.setType(type);
        n.setMessage(message.length() > 500 ? message.substring(0, 500) : message);
        n.setCreatedAt(now);
        return n;
    }

    // Solo las mandamos por SSE cuando la transaccion hizo commit; si hay rollback el admin no ve un aviso falso
    private void pushAfterCommit(List<Notification> saved) {
        Runnable push = () -> saved.forEach(n -> notificationStreamHub.push(NotificationResponseDTO.fromEntity(n)));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    push.run();
                }
            });
        } else {
            push.run();
        }
    }
}
