package com.apiproject.controllers.general;

import com.apiproject.controllers.support.Paging;
import org.springframework.data.domain.Pageable;
import com.apiproject.DTOs.General.ShProductCardResponseDTO;
import com.apiproject.DTOs.General.ShProductRequestDTO;
import com.apiproject.DTOs.General.ShProductResponseDTO;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.general.SecondHandProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Catalogo y CRUD de productos de segunda mano. El catalogo activo es publico; lo de "mis
 * productos", crear, editar y dar de baja es del ADMIN dueno.
 */
@Tag(name = "Second Hand Product", description = "CRUD y catalogo de productos de segunda mano")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/sh-product")
public class ShProductController {
    private final SecondHandProductService secondHandProductService;

    @Operation(summary = "Catalogo activo de segunda mano, solo con imagen (filtros opcionales category/search)",
            description = "Sin page/size: array completo. Con page (base 0) y/o size (1..100, default 20): Page.")
    @GetMapping("/search/active")
    public Object getActiveCatalog(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        Pageable pageable = Paging.of(page, size);
        return Paging.body(secondHandProductService.findActiveCatalog(category, search, pageable), pageable);
    }

    @Operation(summary = "Productos de segunda mano del admin autenticado (incluye inactivos)")
    @GetMapping("/my")
    public Object findAllByOwner(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        Pageable pageable = Paging.of(page, size);
        return Paging.body(secondHandProductService.findAllByOwner(authenticatedUser.id(), search, pageable), pageable);
    }

    @Operation(summary = "Detalle de un producto de segunda mano propio")
    @GetMapping("/{id}")
    public ShProductResponseDTO findById(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return secondHandProductService.findByIdOwned(id, authenticatedUser.id());
    }

    @Operation(summary = "Guardar un producto de segunda mano (ADMIN)",
            description = "Body: ShProductRequestDTO (name, price, stock, category, description, timeOfUse, levelOfSecondHandProduct). El dueño sale del token y nace activo; campos extra se ignoran.")
    @PostMapping(value = "/saveShProduct", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ShProductResponseDTO saveShProduct(
            @RequestBody ShProductRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return secondHandProductService.save(request, authenticatedUser.id());
    }

    @Operation(summary = "Borrado suave de un producto de segunda mano (ADMIN)")
    @PostMapping("/deleteSafe")
    public ResponseEntity<ShProductResponseDTO> deleteSafe(
            SecondHandProduct product,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        secondHandProductService.deleteProductSafe(product.getId(), authenticatedUser.id());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "Actualizar un producto de segunda mano (ADMIN)",
            description = "Body: ShProductRequestDTO. Un campo null deja el valor actual, salvo description (se reemplaza).")
    @PutMapping("/update/{id}")
    public ShProductResponseDTO updateProduct(
            @PathVariable long id,
            @RequestBody ShProductRequestDTO request,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser
    ) {
        return secondHandProductService.updateProduct(id, request, authenticatedUser.id());
    }
}
