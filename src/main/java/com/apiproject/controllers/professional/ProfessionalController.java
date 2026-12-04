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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import static org.springframework.http.HttpStatus.CREATED;

@Tag(name = "Profesionales", description = "Perfiles, servicios y confianza de profesionales independientes")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/professionals")
public class ProfessionalController {
    private final ProfessionalProfileService profiles;
    private final ServiceHireService hires;
    private final ProfessionalTrustService trust;

    @Operation(summary = "Mi perfil profesional")
    @GetMapping("/me")
    public ProfessionalProfileDTO mine(@AuthenticationPrincipal AuthenticatedUser user) { return profiles.mine(user.id()); }

    @Operation(summary = "Crear o actualizar mi perfil profesional")
    @PutMapping("/me")
    public ResponseEntity<ProfessionalProfileDTO> upsert(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ProfessionalProfileRequestDTO body) {
        ProfessionalProfileService.UpsertResult result = profiles.upsert(user.id(), body);
        return ResponseEntity.status(result.created() ? CREATED : org.springframework.http.HttpStatus.OK).body(result.profile());
    }

    @Operation(summary = "Subir la foto de mi perfil profesional",
            description = "Multipart 'photo' (solo imagenes): se publica en Cloudinary y reemplaza la foto del perfil. "
                    + "400 si esta vacio o no es imagen, 404 si no hay perfil activo, 413 si supera el tamano maximo.")
    @PatchMapping(value = "/me/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfessionalProfileDTO uploadPhoto(@AuthenticationPrincipal AuthenticatedUser user, @RequestPart("photo") MultipartFile photo) {
        return profiles.uploadPhoto(user.id(), photo);
    }

    @Operation(summary = "Desactivar mi perfil profesional")
    @DeleteMapping("/me")
    public ResponseEntity<Void> deactivate(@AuthenticationPrincipal AuthenticatedUser user) {
        profiles.deactivate(user.id()); return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Agregar un servicio a mi perfil")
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