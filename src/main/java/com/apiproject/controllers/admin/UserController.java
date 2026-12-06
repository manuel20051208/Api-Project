package com.apiproject.controllers.admin;

import com.apiproject.DTOs.Admin.BusinessModulesRequestDTO;
import com.apiproject.DTOs.Admin.UpdateAdminRequestDTO;
import com.apiproject.DTOs.Admin.UpdateStoreLocationRequestDTO;
import com.apiproject.DTOs.Admin.UserResponseDTO;
import com.apiproject.DTOs.Auth.ChangePasswordRequestDTO;
import com.apiproject.DTOs.Auth.LoginAdminRequestDTO;
import com.apiproject.DTOs.Auth.LoginAdminResponseDTO;
import com.apiproject.DTOs.Auth.RegisterAdminRequestDTO;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Todo lo del admin: login, registro, perfil, foto, ubicacion, modulos del negocio y contrasena.
 * Login y registro son publicos; el resto exige ADMIN y saca el id del token.
 */
@Tag(name = "User", description = "Endpoints for managing users")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/user")
public class UserController {
    private final UserService userService;

    // Publico: devuelve token + refreshToken si las credenciales estan bien.
    @Operation(summary = "Basic login for admin users")
    @PostMapping("/login")
    public LoginAdminResponseDTO login(@RequestBody LoginAdminRequestDTO loginRequestDTO) {
        return userService.login(loginRequestDTO.email(), loginRequestDTO.password());
    }

    // Publico: crea la tienda y manda el correo de verificacion (no inicia sesion todavia).
    @Operation(summary = "Basic register for admin users")
    @PostMapping("/register")
    public LoginAdminResponseDTO register(@RequestBody RegisterAdminRequestDTO registerAdminRequestDTO) {
        return userService.register(registerAdminRequestDTO);
    }

    @Operation(summary = "user data (admin)")
    @GetMapping("/admin")
    public UserResponseDTO gerAdminDataForProfile(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return userService.getUserAdmin(authenticatedUser.id());
    }

    @Operation(summary = "Modify the authenticated admin profile (fullName, email, phone, businessName, colorTypes)")
    @PatchMapping(value = "/modify")
    public UserResponseDTO modify(
            @RequestBody UpdateAdminRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser){
        return userService.modifyData(authenticatedUser.id(), request);
    }

    @Operation(summary = "Cambiar la contrasena del admin autenticado",
            description = "Body { currentPassword, newPassword } (min 8). 204 si cambia; 400 si la actual no "
                    + "coincide, falta un campo o la nueva es corta/igual. Cierra todas sus sesiones (refresh tokens).")
    @PatchMapping("/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(
            @RequestBody ChangePasswordRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        userService.changePassword(authenticatedUser.id(), request);
    }

    @Operation(summary = "Fijar la ubicacion de la tienda",
            description = "Body { latitude, longitude, address? } en grados decimales (WGS84). Con ubicacion, "
                    + "la tienda aparece en GET /api/stores/nearby. 400 si faltan o estan fuera de rango.")
    @PutMapping("/location")
    public UserResponseDTO updateLocation(
            @RequestBody UpdateStoreLocationRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        return userService.updateLocation(authenticatedUser.id(), request);
    }

    @Operation(summary = "Modulos del negocio: tienda y/o servicios",
            description = "Body { storeEnabled, servicesEnabled } (los dos obligatorios, al menos uno true; si no 400). "
                    + "Sin tienda, los productos no salen en el catalogo, el mapa ni el buscador. Sin servicios, el perfil "
                    + "profesional queda inactivo (no se borra). Devuelve el perfil del admin.")
    @PatchMapping("/business-modules")
    public UserResponseDTO updateBusinessModules(
            @RequestBody BusinessModulesRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        return userService.updateBusinessModules(authenticatedUser.id(), request);
    }

    @Operation(summary = "Quitar la ubicacion de la tienda", description = "La tienda deja de salir en /api/stores/nearby.")
    @DeleteMapping("/location")
    public UserResponseDTO clearLocation(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        return userService.clearLocation(authenticatedUser.id());
    }

    @Operation(summary = "Upload a profile photo")
    @PatchMapping(value = "/upload-profile", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UserResponseDTO uploadPhoto(
            @RequestPart("profilePhoto") MultipartFile profilePhoto,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) throws IOException {
        return userService.subirFotoPerfil(authenticatedUser.id(), profilePhoto);
    }
}
