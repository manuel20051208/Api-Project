package com.apiproject.controllers.general;

import com.apiproject.DTOs.General.NearbyStoreDTO;
import com.apiproject.services.general.StoreLocatorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Store locator", description = "Vendedores (tiendas) cercanos a una ubicacion")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stores")
public class StoreLocatorController {

    private final StoreLocatorService storeLocatorService;

    @Operation(
            summary = "Tiendas cercanas",
            description = "Publico. lat/lng en grados decimales (p.ej. de navigator.geolocation). radiusKm opcional "
                    + "(default 10, max 100) y limit opcional (default 20, max 50). Devuelve las tiendas que "
                    + "configuraron su ubicacion, ordenadas por distancia en linea recta (distanceKm, 2 decimales)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Tiendas dentro del radio, mas cercanas primero (puede ser vacia)"),
            @ApiResponse(responseCode = "400", description = "Coordenadas faltantes o fuera de rango, radiusKm o limit invalidos")
    })
    @GetMapping("/nearby")
    public List<NearbyStoreDTO> nearby(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(required = false) Integer limit) {
        return storeLocatorService.findNearby(lat, lng, radiusKm, limit);
    }
}
