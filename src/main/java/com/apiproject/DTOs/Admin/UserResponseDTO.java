package com.apiproject.DTOs.Admin;

import com.apiproject.entities.admin.UserAdmin;
import java.math.BigDecimal;
import com.apiproject.enums.ColorTypes;

/** Devolvemos el perfil de la tienda con sus datos publicos y modulos activos. */
public record UserResponseDTO(
        Long id,
        String fullName,
        String email,
        Long phone,
        String photo,
        String businessName,
        ColorTypes colorTypes,
        // ubicacion de la tienda (V17); null si no la configuro
        BigDecimal latitude,
        BigDecimal longitude,
        String address,
        // modulos del negocio (V29)
        boolean storeEnabled,
        boolean servicesEnabled) {

    public static UserResponseDTO fromEntity(UserAdmin userAdmin) {
        return new UserResponseDTO(
                userAdmin.getId(),
                userAdmin.getFullName(),
                userAdmin.getEmail(),
                userAdmin.getPhone(),
                userAdmin.getProfilePhotoUrl(),
                userAdmin.getBusinessName(),
                userAdmin.getColorTypes(),
                userAdmin.getLatitude(),
                userAdmin.getLongitude(),
                userAdmin.getStoreAddress(),
                userAdmin.isStoreEnabled(),
                userAdmin.isServicesEnabled());
    }
}
