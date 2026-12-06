package com.apiproject.controllers.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.controllers.support.Paging;
import com.apiproject.enums.HireStatus;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.professional.ServiceHireService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static org.springframework.http.HttpStatus.CREATED;

/**
 * Contrataciones de servicios: el cliente solicita, el admin acepta/rechaza/completa y el cliente
 * reseña al terminar. El detalle y la cancelacion los ven las dos partes; el service valida que
 * quien pregunta sea parte de la contratacion.
 */
@Tag(name = "Contrataciones", description = "Solicitudes, decisiones y reseñas verificadas")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/hires")
public class ServiceHireController {
    private final ServiceHireService hires;

    @Operation(summary = "Trabajos que solicite (CLIENT)")
    @GetMapping("/my")
    public Page<HireDTO> my(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(required = false) String status,
                            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return hires.madeBy(user.id(), status, Paging.of(page == null ? 0 : page, size == null ? 20 : size));
    }

    @Operation(summary = "Solicitudes recibidas por mi negocio (ADMIN con servicios)")
    @GetMapping("/incoming")
    public Page<HireDTO> incoming(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(required = false) String status,
                                  @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return hires.incoming(user.id(), status, Paging.of(page == null ? 0 : page, size == null ? 20 : size));
    }

    @Operation(summary = "Detalle de una contratacion para sus participantes (el CLIENT que contrato o el ADMIN contratado)")
    @GetMapping("/{id}")
    public HireDTO get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) { return hires.get(party(user), id); }

    @Operation(summary = "Aceptar una solicitud (ADMIN)")
    @PostMapping("/{id}/accept")
    public HireDTO accept(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id, @Valid @RequestBody(required = false) HireDecisionDTO body) {
        return hires.decide(user.id(), id, HireStatus.ACCEPTED, body);
    }

    @Operation(summary = "Rechazar una solicitud (ADMIN)")
    @PostMapping("/{id}/reject")
    public HireDTO reject(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id, @Valid @RequestBody(required = false) HireDecisionDTO body) {
        return hires.decide(user.id(), id, HireStatus.REJECTED, body);
    }

    @Operation(summary = "Marcar un trabajo aceptado como completado (ADMIN)")
    @PostMapping("/{id}/complete")
    public HireDTO complete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id) { return hires.complete(user.id(), id); }

    @Operation(summary = "Cancelar una solicitud pendiente o aceptada (cualquiera de las dos partes)")
    @PostMapping("/{id}/cancel")
    public HireDTO cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id, @Valid @RequestBody(required = false) HireDecisionDTO body) {
        return hires.cancel(party(user), id, body);
    }

    @Operation(summary = "Reseñar un trabajo completado (CLIENT)")
    @PostMapping("/{id}/review")
    public ResponseEntity<HireReviewDTO> review(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long id, @Valid @RequestBody HireReviewRequestDTO body) {
        return ResponseEntity.status(CREATED).body(hires.review(user.id(), id, body));
    }

    // Arma el "quien pregunta" segun el rol; los ids de cliente y admin pueden chocar, por eso va el tipo.
    private static ServiceHireService.Party party(AuthenticatedUser user) {
        return user.isAdmin() ? ServiceHireService.Party.admin(user.id()) : ServiceHireService.Party.client(user.id());
    }
}
