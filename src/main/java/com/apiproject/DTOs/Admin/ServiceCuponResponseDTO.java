package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

import com.apiproject.entities.admin.ServiceCupon;
import com.apiproject.repositories.projection.CuponAdminProjection;

import java.time.LocalDateTime;

/** Devolvemos el cupon de servicio con su vigencia y disponibilidad. */
public record ServiceCuponResponseDTO(
        Long id,
        String serviceCuponCode,
        LocalDateTime cuponDateLimit,
        BigDecimal discount,
        Integer quantity,
        boolean active,
        Long ownerId,
        LocalDateTime startDate,
        boolean appliesToAll
) {
    // Armamos la respuesta del listado sin cargar las relaciones de la entidad.
    public static ServiceCuponResponseDTO fromProjection(CuponAdminProjection projection) {
        return new ServiceCuponResponseDTO(
                projection.getId(),
                projection.getCuponCode(),
                projection.getCuponDateLimit(),
                projection.getDiscount(),
                projection.getQuantity(),
                isActive(projection.getStartDate(), projection.getCuponDateLimit(), projection.getQuantity()),
                projection.getOwnerId(),
                projection.getStartDate(),
                projection.getAppliesToAll()
        );
    }

    // Armamos la respuesta cuando el servicio ya tiene cargado su cupon.
    public static ServiceCuponResponseDTO fromEntity(ServiceCupon cupon, Long ownerId) {
        return new ServiceCuponResponseDTO(
                cupon.getId(),
                cupon.getServiceCuponCode(),
                cupon.getCuponDateLimit(),
                cupon.getDiscount(),
                cupon.getQuantity(),
                isActive(cupon.getStartDate(), cupon.getCuponDateLimit(), cupon.getQuantity()),
                ownerId,
                cupon.getStartDate(),
                cupon.isAppliesToAll()
        );
    }

    private static boolean isActive(LocalDateTime startDate, LocalDateTime endDate, Integer quantity) {
        return CuponResponseDTO.isUsable(endDate, quantity)
                && (startDate == null || !startDate.isAfter(LocalDateTime.now()));
    }
}
