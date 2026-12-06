package com.apiproject.events;

import com.apiproject.DTOs.Chat.ChatMessageDTO;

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
    /**
     * El admin cambio sus modulos (V29). Se escucha en la misma transaccion (ProfessionalProfileService):
     * sin servicios su perfil profesional queda inactivo; con servicios vuelve a estar activo.
     */
    public record BusinessModulesChanged(Long adminId, boolean servicesEnabled) {
    }

    public record HireChanged(
            Long hireId,
            String change,
            /** Cuenta ADMIN del profesional (V29). */
            Long professionalAdminId,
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

    /** Mensaje nuevo en un chat cliente <-> tienda (V30). Se entrega por SSE a las dos partes. */
    public record ChatMessageSent(ChatMessageDTO message, Long clientId, Long adminId) {
    }

    /** Una parte leyo el chat: la otra ve el "visto" (readerRole: CLIENT | ADMIN). */
    public record ChatRead(Long conversationId, String readerRole, Long clientId, Long adminId,
                           LocalDateTime readAt) {
    }

    /** Una parte esta escribiendo (no se guarda): solo se avisa a la otra. */
    public record ChatTyping(Long conversationId, String senderRole, Long clientId, Long adminId) {
    }
}
