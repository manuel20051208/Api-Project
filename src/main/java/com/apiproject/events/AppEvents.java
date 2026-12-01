package com.apiproject.events;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Eventos de negocio que generan notificaciones (y algunos correos). Se publican dentro de la
 * transaccion y los listeners los procesan solo despues del commit.
 */
public final class AppEvents {

    private AppEvents() {
    }

    /** Una tienda asigno o envio un cupon a uno o varios clientes. kind: producto | segunda mano | servicio. */
    public record CouponAssigned(
            Long adminId,
            String storeName,
            String kind,
            String code,
            BigDecimal discount,
            LocalDateTime dateLimit,
            List<Long> clientIds
    ) {
    }

    /** Se cancelo (total o parcial) una venta. cancelledByAdmin: la tienda; si no, el cliente. */
    public record SaleCancelled(
            Long saleId,
            boolean secondHand,
            Long adminId,
            Long clientId,
            boolean cancelledByAdmin,
            boolean fullyCancelled,
            int itemsCancelled,
            BigDecimal refundedNow
    ) {
    }

    /** Un cliente reseno un producto de la tienda. */
    public record ReviewCreated(
            Long adminId,
            Long clientId,
            Long productId,
            String productName,
            int stars
    ) {
    }
}
