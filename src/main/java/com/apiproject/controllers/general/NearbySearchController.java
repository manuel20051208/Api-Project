package com.apiproject.controllers.general;

import com.apiproject.DTOs.Search.NearbyProductStoreDTO;
import com.apiproject.services.search.NearbyProductSearchService;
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

/**
 * "Lo que busco, cerca de mi": cruza la busqueda de productos con las tiendas dentro del radio.
 * Publico (el cliente manda sus coordenadas) y devuelve cada tienda con los productos que pegan.
 */
@Tag(name = "Product search", description = "Busqueda de productos en tiendas cercanas")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/search")
public class NearbySearchController {

    private final NearbyProductSearchService nearbyProductSearchService;

    @Operation(summary = "Productos cerca de mi",
            description = "Publico. Busca q entre tiendas en el radio indicado y ordena por relevancia y cercania. "
                    + "radiusKm default 10, max 100; limit default 10, max 25; productsPerStore default 3, max 10. "
                    + "Para ir a una tienda, llamar a GET /api/stores/{adminId}/route.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Tiendas con productos coincidentes, o lista vacia"),
            @ApiResponse(responseCode = "400", description = "Consulta, coordenadas, radio o limites invalidos")
    })
    @GetMapping("/nearby")
    public List<NearbyProductStoreDTO> nearby(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer productsPerStore,
            @RequestParam(required = false) String productType,
            @RequestParam(required = false) String category) {
        return nearbyProductSearchService.search(q, lat, lng, radiusKm, limit, productsPerStore, productType, category);
    }
}
