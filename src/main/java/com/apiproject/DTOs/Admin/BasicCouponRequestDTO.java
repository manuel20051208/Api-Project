package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Body de POST /api/cupons/basic, /api/sh-cupons/basic y /api/services-cupons/basic.
 * Cupon basico: solo codigo, vigencia y porcentaje. Aplica a toda la tienda (applies_to_all),
 * sin limite de cantidad (quantity null) y sin asignar a clientes: es publico, 1 uso por cliente.
 * Productos elegidos, cantidad y asignaciones son de la creacion avanzada (POST sin /basic).
 *
 * @param cuponCode codigo (1..15 caracteres, unico sin distinguir mayusculas)
 * @param startDate desde cuando vale (obligatoria; puede ser pasada o ahora)
 * @param endDate   hasta cuando vale (obligatoria, futura y posterior a startDate) = cuponDateLimit
 * @param discount  porcentaje, mayor que 0 y hasta 100
 */
public record BasicCouponRequestDTO(
        String cuponCode,
        LocalDateTime startDate,
        LocalDateTime endDate,
        BigDecimal discount
) {
}
