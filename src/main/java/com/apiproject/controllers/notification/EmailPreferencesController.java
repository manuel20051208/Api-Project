package com.apiproject.controllers.notification;

import com.apiproject.DTOs.Client.EmailPreferencesDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.notification.EmailPreferencesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Preferencias para apagar los correos de eventos (compras, cupones, cancelaciones, contrataciones).
 * Los correos de seguridad (verificar correo, restablecer contrasena) no se pueden apagar.
 * Sirve para CLIENT y ADMIN, cada uno con sus propias opciones.
 */
@Tag(name = "Preferencias de correo", description = "V31: apagar correos de eventos (no los de seguridad)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/email-preferences")
public class EmailPreferencesController {

    private final EmailPreferencesService service;

    @Operation(summary = "Preferencias de la cuenta del token. CLIENT: purchases, coupons, cancellations, hires; ADMIN: solo hires")
    @GetMapping
    public ResponseEntity<EmailPreferencesDTO> get(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(service.get(type(user), user.id()));
    }

    @Operation(summary = "Cambia las preferencias (campo null = no cambiar). Devuelve el estado final")
    @PutMapping
    public ResponseEntity<EmailPreferencesDTO> update(@AuthenticationPrincipal AuthenticatedUser user,
                                                      @RequestBody EmailPreferencesDTO request) {
        return ResponseEntity.ok(service.update(type(user), user.id(), request));
    }

    private static String type(AuthenticatedUser user) {
        return user.isAdmin() ? EmailPreferencesService.ADMIN : EmailPreferencesService.CLIENT;
    }
}
