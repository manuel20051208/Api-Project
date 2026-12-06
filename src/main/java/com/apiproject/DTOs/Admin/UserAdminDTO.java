package com.apiproject.DTOs.Admin;

import com.apiproject.entities.admin.UserAdmin;
import lombok.NonNull;

/** Devolvemos los datos basicos de la cuenta del admin. */
public record UserAdminDTO(
        String businessName,
        String fullName,
        Long phone,
        String email) {

    public static UserAdminDTO fromEntity(@NonNull UserAdmin userAdmin) {
        return new UserAdminDTO(
                userAdmin.getBusinessName(),
                userAdmin.getFullName(),
                userAdmin.getPhone(),
                userAdmin.getEmail());
    }
}
