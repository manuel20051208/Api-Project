package com.apiproject.controllers.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.controllers.support.Paging;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.professional.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.OK;

/**
 * Perfil de servicios del negocio (ADMIN), su catalogo de servicios, la ficha publica, la
 * confianza y el dashboard de contrataciones. El perfil y los servicios son del ADMIN; la ficha,
 * reseñas y estadisticas se pueden ver sin sesion.
 */
@Tag(name = "Profesionales", description = "Perfil de servicios del negocio (ADMIN), ficha publica y confianza")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/professionals")
public class ProfessionalController {
    private final ProfessionalProfileService profiles;
    private final ServiceHireService hires;
    private final ProfessionalTrustService trust;
    private final ProfessionalDashboardService dashboard;

    @Operation(summary = "Perfil de servicios de mi negocio (ADMIN)")
    @GetMapping("/me")
    public ProfessionalProfileDTO mine(@AuthenticationPrincipal AuthenticatedUser user) { return profiles.mine(user.id()); }

    @Operation(summary = "Crear o actualizar el perfil de servicios (ADMIN)",
            description = "Activa el modulo SERVICIOS del negocio. Foto, telefono y direccion son los de la cuenta del admin; "
                    + "latitude/longitude/address opcionales actualizan la ubicacion del negocio (400 si no tiene ninguna).")
    @PutMapping("/me")
    public ResponseEntity<ProfessionalProfileDTO> upsert(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ProfessionalProfileRequestDTO body) {
        ProfessionalProfileService.UpsertResult result = profiles.upsert(user.id(), body);
        return ResponseEntity.status(result.created() ? CREATED : OK).body(result.profile());
    }

    @Operation(summary = "Subir la foto del negocio desde el perfil de servicios (ADMIN)",
            description = "Multipart 'photo' (solo imagenes): reemplaza la foto de la cuenta del admin en Cloudinary (la misma de "
                    + "/api/user/upload-profile). 400 si esta vacio o no es imagen, 404 si no hay perfil activo, 413 si es muy grande.")
    @PatchMapping(value = "/me/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfessionalProfileDTO uploadPhoto(@AuthenticationPrincipal AuthenticatedUser user, @RequestPart("photo") MultipartFile photo) {
        return profiles.uploadPhoto(user.id(), photo);
    }

    @Operation(summary = "Apagar el modulo SERVICIOS (el perfil queda inactivo, no se borra; 409 si la tienda tambien esta apagada)")
    @DeleteMapping("/me")
    public ResponseEntity<Void> deactivate(@AuthenticationPrincipal AuthenticatedUser user) {
        profiles.deactivate(user.id()); return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Agregar un servicio (mismo catalogo que /api/services)")
    @PostMapping("/me/services")
    public ResponseEntity<ProfessionalOfferingDTO> createOffering(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ProfessionalOfferingRequestDTO body) {
        return ResponseEntity.status(CREATED).body(profiles.createOffering(user.id(), body));
    }

    @Operation(summary = "Actualizar uno de mis servicios")
    @PutMapping("/me/services/{id}")
    public ProfessionalOfferingDTO updateOffering(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id, @Valid @RequestBody ProfessionalOfferingRequestDTO body) {
        return profiles.updateOffering(user.id(), id, body);
    }

    @Operation(summary = "Desactivar uno de mis servicios")
    @DeleteMapping("/me/services/{id}")
    public ResponseEntity<Void> deactivateOffering(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) {
        profiles.deactivateOffering(user.id(), id); return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Dashboard de servicios de mi negocio (ADMIN)",
            description = "from/to yyyy-MM-dd (default: ultimos 30 dias, maximo 366). Contrataciones por estado, ingresos de las "
                    + "completadas, ticket promedio, confianza, serie diaria y servicios mas contratados.")
    @GetMapping("/me/dashboard")
    public ProfessionalDashboardDTO dashboard(@AuthenticationPrincipal AuthenticatedUser user,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return dashboard.dashboard(user.id(), from, to);
    }

    @Operation(summary = "Estadisticas publicas de confianza de la plataforma")
    @GetMapping("/stats")
    public PlatformTrustStatsDTO stats() { return trust.platform(); }

    @Operation(summary = "Ficha publica de un profesional")
    @GetMapping("/{id}")
    public ProfessionalProfileDTO get(@PathVariable Long id) { return profiles.publicProfile(id); }

    @Operation(summary = "Reseñas verificadas de un profesional")
    @GetMapping("/{id}/reviews")
    public Page<HireReviewDTO> reviews(@PathVariable Long id, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return hires.reviews(id, Paging.of(page == null ? 0 : page, size == null ? 20 : size));
    }

    @Operation(summary = "Confianza de un profesional")
    @GetMapping("/{id}/trust")
    public ProfessionalTrustDTO trust(@PathVariable Long id) { return trust.forProfile(id); }

    @Operation(summary = "Solicitar un trabajo a un profesional")
    @PostMapping("/{profileId}/hires")
    public ResponseEntity<HireDTO> hire(@PathVariable Long profileId, @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody HireRequestDTO body) {
        return ResponseEntity.status(CREATED).body(hires.create(user.id(), profileId, body));
    }
}
