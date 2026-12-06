package com.apiproject.controllers.admin;

import com.apiproject.controllers.support.Paging;
import org.springframework.data.domain.Pageable;
import com.apiproject.DTOs.Admin.ServiceRequestDTO;
import com.apiproject.DTOs.Admin.ServiceResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.ServiceOfferedService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Catalogo de servicios que ofrece la tienda (los que se contratan en /api/hires).
 * El admin crea/edita/borra los suyos y cualquiera puede ver el catalogo de una tienda.
 */
@Tag(name = "Services Offered", description = "CRUD de servicios ofrecidos por la tienda")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/services")
public class ServiceOfferedController {
    private final ServiceOfferedService serviceOfferedService;

    @Operation(summary = "Crear un servicio (ADMIN)")
    @PostMapping
    public ServiceResponseDTO create(
            @RequestBody ServiceRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return serviceOfferedService.create(request, authenticatedUser.id());
    }

    // Sin page/size devuelve el array completo (lo que espera el front hoy); con ellos, un Page.
    @Operation(summary = "Listar los servicios del admin autenticado")
    @GetMapping("/my")
    public Object findAllByOwner(@AuthenticationPrincipal AuthenticatedUser authenticatedUser,
                                 @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer size) {
        Pageable pageable = Paging.of(page, size);
        return Paging.body(serviceOfferedService.findAllByOwner(authenticatedUser.id(), pageable), pageable);
    }

    // Publico: es la vitrina de servicios de la tienda, con busqueda y paginacion opcionales.
    @Operation(summary = "Catalogo publico de servicios de una tienda por id del admin")
    @GetMapping("/catalog/{ownerId}")
    public Object findCatalog(
            @PathVariable Long ownerId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        Pageable pageable = Paging.of(page, size);
        return Paging.body(serviceOfferedService.findCatalog(ownerId, search, pageable), pageable);
    }

    @Operation(summary = "Actualizar un servicio del admin autenticado")
    @PutMapping("/{id}")
    public ServiceResponseDTO update(
            @PathVariable Long id,
            @RequestBody ServiceRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return serviceOfferedService.update(id, request, authenticatedUser.id());
    }

    @Operation(summary = "Eliminar un servicio del admin autenticado")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        serviceOfferedService.delete(id, authenticatedUser.id());
        return ResponseEntity.noContent().build();
    }
}
