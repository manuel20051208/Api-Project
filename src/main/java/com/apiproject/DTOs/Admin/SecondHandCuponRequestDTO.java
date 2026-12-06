package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import java.time.LocalDateTime;
import java.util.List;

/** Recibimos los datos para crear o editar un cupon de segunda mano. */
public record SecondHandCuponRequestDTO(
        String shCuponCode,
        LocalDateTime cuponDateLimit,
        BigDecimal discount,
        Integer quantity,
        List<Long> shProductIds,
        LocalDateTime startDate
) {
}
