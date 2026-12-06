package com.apiproject.DTOs.Client;

import com.apiproject.entities.admin.UserAdmin;

import java.math.BigDecimal;

/** Devolvemos la ficha publica de una tienda para que el cliente vea como contactarla. */
public record ClientDescriptionAboutUsersDTO(
        Long id,
        String businessName,
        String photo,
        // ubicacion publica de la tienda (V17); null si no la configuro
        BigDecimal latitude,
        BigDecimal longitude,
        String address
) {
    public static ClientDescriptionAboutUsersDTO fromEntity(UserAdmin admin) {
        return new ClientDescriptionAboutUsersDTO(
                admin.getId(),
                admin.getBusinessName(),
                admin.getProfilePhoto(),
                admin.getLatitude(),
                admin.getLongitude(),
                admin.getStoreAddress());
    }
}
