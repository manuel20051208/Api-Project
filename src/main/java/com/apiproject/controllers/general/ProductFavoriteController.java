package com.apiproject.controllers.general;

import com.apiproject.DTOs.General.ProductFavoriteResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.general.ProductFavoriteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Favoritos del cliente. El id sale del token, asi que un cliente solo ve y cambia los suyos.
 * Marcar/quitar es idempotente para que el corazon del catalogo no falle si se toca dos veces.
 */
@Tag(name = "Favorites", description = "Productos favoritos del cliente autenticado")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/favorites")
public class ProductFavoriteController {

    private final ProductFavoriteService productFavoriteService;

    @Operation(summary = "Mis favoritos paginados (mas recientes primero), con datos del producto y su primera imagen")
    @GetMapping("/my")
    public Page<ProductFavoriteResponseDTO> findMine(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return productFavoriteService.findMine(authenticatedUser.id(), page, size);
    }

    @Operation(summary = "Solo los ids de mis productos favoritos (para pintar los corazones del catalogo)")
    @GetMapping("/my/ids")
    public List<Long> findMyIds(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        return productFavoriteService.findMyProductIds(authenticatedUser.id());
    }

    @Operation(summary = "Marca un producto como favorito (idempotente)")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Favorito creado"),
            @ApiResponse(responseCode = "204", description = "Ya era favorito"),
            @ApiResponse(responseCode = "404", description = "El producto no existe o esta inactivo")
    })
    @PutMapping("/{productId}")
    public ResponseEntity<Void> add(
            @PathVariable Long productId,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        boolean created = productFavoriteService.add(authenticatedUser.id(), productId);
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.NO_CONTENT).build();
    }

    @Operation(summary = "Quita un producto de favoritos (idempotente)")
    @DeleteMapping("/{productId}")
    public ResponseEntity<Void> remove(
            @PathVariable Long productId,
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        productFavoriteService.remove(authenticatedUser.id(), productId);
        return ResponseEntity.noContent().build();
    }
}
