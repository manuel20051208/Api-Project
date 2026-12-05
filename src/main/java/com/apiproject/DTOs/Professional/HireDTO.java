package com.apiproject.DTOs.Professional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Una contratacion vista por el cliente que contrato o por el profesional contratado. */
public record HireDTO(
        Long id,
        Long profileId,
        String professionalName,
        String professionalPhoto,
        Long clientId,
        String clientName,
        Long professionalServiceId,
        String serviceTitle,
        String description,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        LocalDateTime scheduledFor,
        BigDecimal agreedPrice,
        String status,
        String cancelledBy,
        String responseNote,
        LocalDateTime createdAt,
        LocalDateTime respondedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        boolean reviewed,
        /** V31: cupon de servicio aplicado (null si no uso cupon) */
        String cuponCode,
        /** V31: porcentaje de descuento del cupon (null si no uso cupon) */
        BigDecimal discountPercent,
        /** V31: agreedPrice con el descuento aplicado (null mientras no haya precio; = agreedPrice sin cupon) */
        BigDecimal finalPrice
) {}
