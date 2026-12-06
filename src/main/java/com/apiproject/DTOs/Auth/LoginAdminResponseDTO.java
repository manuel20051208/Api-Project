package com.apiproject.DTOs.Auth;

import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.enums.ColorTypes;

/** Devolvemos los datos y tokens de la sesion del admin, o su registro pendiente de verificar. */
public record LoginAdminResponseDTO(
        Long id,
        String fullName,
        String email,
        Number phone,
        String businessName,
        String photo,
        ColorTypes colorTypes,
        String accountType,
        String token,
        String message,
        // Para renovar la sesion en POST /api/auth/refresh
        String refreshToken) {

    // Armamos la sesion con los tokens despues de autenticar al admin.
    public static LoginAdminResponseDTO fromAdmin(UserAdmin userAdmin, String token, String refreshToken) {
        return new LoginAdminResponseDTO(
                userAdmin.getId(),
                userAdmin.getFullName(),
                userAdmin.getEmail(),
                userAdmin.getPhone(),
                userAdmin.getBusinessName(),
                userAdmin.getProfilePhotoUrl(),
                userAdmin.getColorTypes(),
                "ADMIN",
                token,
                "Inicio de sesion exitoso",
                refreshToken);
    }

    /** Registro: cuenta creada sin sesion (falta verificar el correo). */
    public static LoginAdminResponseDTO pendingVerification(UserAdmin userAdmin) {
        LoginAdminResponseDTO base = fromAdmin(userAdmin, null, null);
        return new LoginAdminResponseDTO(base.id(), base.fullName(), base.email(), base.phone(), base.businessName(),
                base.photo(), base.colorTypes(), base.accountType(), null,
                "Cuenta creada. Te enviamos un correo para verificarla antes de iniciar sesion.", null);
    }
}
