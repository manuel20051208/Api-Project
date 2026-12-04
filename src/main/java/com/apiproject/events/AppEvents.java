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

    /**
     * Cambio en una contratacion de un profesional (V27/V28). change: CREATED, ACCEPTED, REJECTED,
     * COMPLETED, CANCELLED o REVIEWED. professionalClientId = cuenta CLIENT del profesional;
     * clientId = quien contrato. cancelledBy: CLIENT | PROFESSIONAL (solo en CANCELLED). rating solo en REVIEWED.
     */
    public record HireChanged(
            Long hireId,
            String change,
            Long professionalClientId,
            String professionalName,
            Long clientId,
            String clientName,
            String serviceTitle,
            String description,
            LocalDateTime scheduledFor,
            BigDecimal agreedPrice,
            String note,
            String cancelledBy,
            Integer rating
    ) {
        public static final String CREATED = "CREATED";
        public static final String ACCEPTED = "ACCEPTED";
        public static final String REJECTED = "REJECTED";
        public static final String COMPLETED = "COMPLETED";
        public static final String CANCELLED = "CANCELLED";
        public static final String REVIEWED = "REVIEWED";
    }
}
