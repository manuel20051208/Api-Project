package com.apiproject.controllers.admin;

import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.RankingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Top 3 de clientes y productos del admin. Sin fechas usa las vistas materializadas (rapidas,
 * se refrescan cada 5 min); con from/to consulta las tablas en vivo para que el rango sea exacto.
 */
@Tag(name = "Rankings", description = "Top clients and products rankings")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/rankings")
public class RankingsController {

    private final RankingsService rankingsService;

    // Clientes que mas compraron; el admin se filtra del token para no mezclar tiendas.
    @Operation(summary = "Get the top 3 best clients by number of purchases",
            description = "from/to opcionales (yyyy-MM-dd, inclusivos). Sin ellos: historico completo (vista materializada, refresco cada 5 min).")
    @GetMapping("/best-clients")
    public List<TheThreeBestClients> getBestClients(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return rankingsService.getBestClients(authenticatedUser.id(), from, to);
    }

    // Productos mas vendidos (normales + segunda mano, con su tipo en la respuesta).
    @Operation(summary = "Get the top 3 best products by number of purchases",
            description = "from/to opcionales (yyyy-MM-dd, inclusivos). Sin ellos: historico completo (vista materializada, refresco cada 5 min).")
    @GetMapping("/best-products")
    public List<TheThreeBestProducts> getBestProducts(
            @AuthenticationPrincipal AuthenticatedUser authenticatedUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return rankingsService.getBestProducts(authenticatedUser.id(), from, to);
    }
}
