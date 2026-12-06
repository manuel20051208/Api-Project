package com.apiproject.controllers.admin;

import com.apiproject.repositories.projection.SaleItemViewProjection;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.SaleItemViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Historial de ventas del admin. Lee de la vista view_of_sales (normales + segunda mano con
 * sale_type) y permite paginar o buscar por nombre de cliente/producto. Solo ADMIN.
 */
@Tag(name = "Sales History", description = "Endpoints for listing and searching sales history")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/sales-items")
public class SalesItemViewController {
    private final SaleItemViewService saleItemViewService;

    // Pagina de verdad contra la vista; el service limita size a 200 y cachea por pagina.
    @Operation(summary = "Get the sales history of the admin, paginated (page base 0, size 1-200)")
    @GetMapping("/show-with-no-restrinction")
    public Page<SaleItemViewProjection> searchAll(@AuthenticationPrincipal AuthenticatedUser authenticatedUser,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return saleItemViewService.showEverythingWithNoRestriction(authenticatedUser.id(), page, size);
    }

    // Lista corta para vistas rapidas; sizePage tambien esta topado (antes se podia pedir todo).
    @Operation(summary = "Get a limited paginated list of sales history")
    @GetMapping("/show-with-limits")
    public Page<SaleItemViewProjection> showOnlyOnePart(@AuthenticationPrincipal AuthenticatedUser authenticatedUser,
                                                        @RequestParam int sizePage) {
        return saleItemViewService.showEverythingWithLimits(authenticatedUser.id(), sizePage);
    }

    // Busqueda por nombre de cliente (parcial, sin distinguir mayusculas) en las ventas del admin.
    @Operation(summary = "Search sales history by client name")
    @GetMapping("/client")
    public List<SaleItemViewProjection> searchAllClientByName(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam("clientName") String clientName) {
        return saleItemViewService.showClientByName(authenticatedUser.id(), clientName);
    }

    // Busqueda por nombre de producto en el historial de ventas del admin.
    @Operation(summary = "Search sales history by product name")
    @GetMapping("/product")
    public List<SaleItemViewProjection> searchAllByProductName(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam("productName") String productName) {
        return saleItemViewService.showProductByName(authenticatedUser.id(), productName);
    }
}