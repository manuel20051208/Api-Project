package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import java.time.LocalDateTime;

/**
 * Creacion/edicion AVANZADA de cupon de servicios. Los cupones de servicios siempre valen para
 * todos los servicios de la tienda (no hay enlaces por servicio); lo avanzado es quantity y poder
 * asignarlo a clientes. Editar un cupon basico por aqui lo vuelve avanzado.
 * startDate opcional: null = vale desde ya.
 */
public record ServiceCuponRequestDTO(
        String serviceCuponCode,
        LocalDateTime cuponDateLimit,
        BigDecimal discount,
        Integer quantity,
        LocalDateTime startDate
) {
}
