package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.repositories.projection.SecondHandCuponAdminProjection;

import java.time.LocalDateTime;
import java.util.List;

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
    public static SecondHandCuponResponseDTO fromProjection(SecondHandCuponAdminProjection projection, List<Long> shProductIds) {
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

    public static boolean isUsable(LocalDateTime startDate, LocalDateTime endDate, Integer quantity) {
        return (startDate == null || !startDate.isAfter(LocalDateTime.now()))
                && CuponResponseDTO.isUsable(endDate, quantity);
    }
}
