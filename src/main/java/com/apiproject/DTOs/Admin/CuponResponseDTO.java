package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.entities.admin.Cupon;
import com.apiproject.repositories.projection.CuponAdminProjection;

import java.time.LocalDateTime;
import java.util.List;

public record CuponResponseDTO(
        Long id,
        String cuponCode,
        LocalDateTime cuponDateLimit,
        BigDecimal discount,
        Integer quantity,
        boolean active,
        Long ownerId,
        List<Long> productIds,
        LocalDateTime startDate,
        boolean appliesToAll
) {
    public static CuponResponseDTO fromProjection(CuponAdminProjection projection, List<Long> productIds) {
        return new CuponResponseDTO(
                projection.getId(),
                projection.getCuponCode(),
                projection.getCuponDateLimit(),
                projection.getDiscount(),
                projection.getQuantity(),
                isUsable(projection.getCuponDateLimit(), projection.getQuantity(), projection.getStartDate()),
                projection.getOwnerId(),
                productIds,
                projection.getStartDate(),
                projection.getAppliesToAll()
        );
    }

    public static CuponResponseDTO fromEntity(Cupon cupon, Long ownerId, List<Long> productIds) {
        return new CuponResponseDTO(
                cupon.getId(),
                cupon.getCuponCode(),
                cupon.getCuponDateLimit(),
                cupon.getDiscount(),
                cupon.getQuantity(),
                isUsable(cupon.getCuponDateLimit(), cupon.getQuantity(), cupon.getStartDate()),
                ownerId,
                productIds,
                cupon.getStartDate(),
                cupon.isAppliesToAll()
        );
    }

    public static boolean isUsable(LocalDateTime cuponDateLimit, Integer quantity) {
        return isUsable(cuponDateLimit, quantity, null);
    }

    public static boolean isUsable(LocalDateTime cuponDateLimit, Integer quantity, LocalDateTime startDate) {
        return cuponDateLimit != null
                && cuponDateLimit.isAfter(LocalDateTime.now())
                && (startDate == null || !startDate.isAfter(LocalDateTime.now()))
                && (quantity == null || quantity > 0);
    }
}
