package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.repositories.projection.CuponAdminProjection;

import java.time.LocalDateTime;
import java.util.List;

/** Devolvemos el cupon de segunda mano con sus productos y su disponibilidad. */
public record SecondHandCuponResponseDTO(
        Long id,
        String shCuponCode,
        LocalDateTime cuponDateLimit,
        BigDecimal discount,
        Integer quantity,
        boolean active,
        Long ownerId,
        List<Long> shProductIds,
        LocalDateTime startDate,
        boolean appliesToAll
) {
    // Armamos la respuesta del listado desde la proyeccion y los productos vinculados.
    public static SecondHandCuponResponseDTO fromProjection(CuponAdminProjection projection, List<Long> shProductIds) {
        return new SecondHandCuponResponseDTO(
                projection.getId(),
                projection.getCuponCode(),
                projection.getCuponDateLimit(),
                projection.getDiscount(),
                projection.getQuantity(),
                isUsable(projection.getStartDate(), projection.getCuponDateLimit(), projection.getQuantity()),
                projection.getOwnerId(),
                shProductIds,
                projection.getStartDate(),
                projection.getAppliesToAll()
        );
    }

    // Comprobamos la vigencia y los usos antes de marcar disponible el cupon.
    public static boolean isUsable(LocalDateTime startDate, LocalDateTime endDate, Integer quantity) {
        return (startDate == null || !startDate.isAfter(LocalDateTime.now()))
                && CuponResponseDTO.isUsable(endDate, quantity);
    }
}
