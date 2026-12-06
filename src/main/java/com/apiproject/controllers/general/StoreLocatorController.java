package com.apiproject.controllers.general;

import com.apiproject.DTOs.General.NearbyStoreDTO;
import com.apiproject.DTOs.General.StoreRouteComparisonDTO;
import com.apiproject.DTOs.General.StoreRouteDTO;
import com.apiproject.DTOs.General.StoreTripDTO;
import com.apiproject.services.general.StoreLocatorService;
import com.apiproject.services.general.StoreRouteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Tiendas cercanas y rutas por calles con OSRM. Todo publico: el cliente manda sus coordenadas.
 * Primero las tiendas por distancia en linea recta; luego la ruta real (distancia, tiempo y
 * geometria) y comparaciones o recorridos por varias tiendas.
 */
@Tag(name = "Store locator", description = "Vendedores (tiendas) cercanos a una ubicacion y rutas por calles (OSRM)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stores")
public class StoreLocatorController {

    private final StoreLocatorService storeLocatorService;
    private final StoreRouteService storeRouteService;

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

    @Operation(
            summary = "Ruta por calles hasta una tienda",
            description = "Publico. Origen lat/lng del cliente; mode driving (default), walking o cycling. Devuelve "
                    + "distanceKm y durationMin por calles, straightLineKm y geometry (GeoJSON LineString, "
                    + "coordinates en orden [lng, lat]) para dibujar la ruta en el mapa."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Ruta encontrada"),
            @ApiResponse(responseCode = "400", description = "Coordenadas o mode invalidos"),
            @ApiResponse(responseCode = "404", description = "La tienda no existe o no fijo su ubicacion"),
            @ApiResponse(responseCode = "422", description = "No hay camino por calles hasta la tienda"),
            @ApiResponse(responseCode = "503", description = "El servicio de rutas (OSRM) no respondio")
    })
    @GetMapping("/{adminId}/route")
    public StoreRouteDTO route(
            @PathVariable Long adminId,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) String mode) {
        return storeRouteService.routeToStore(adminId, lat, lng, mode);
    }

    @Operation(
            summary = "Comparar tiendas por ruta: cual queda mas cerca",
            description = "Publico. Con adminIds=1,2,3 (max 25) compara esas tiendas; sin adminIds compara las "
                    + "cercanas (radiusKm default 10 max 100, limit default 10 max 25). Ordena por tiempo por calles "
                    + "(rank 1 = la mas rapida, extraMinVsFastest = minutos de mas). Si OSRM no responde devuelve "
                    + "routesAvailable=false y el orden por linea recta (sin error). No trae geometria: para dibujar "
                    + "una, llamar a /{adminId}/route."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Comparacion (stores puede ser vacia)"),
            @ApiResponse(responseCode = "400", description = "Coordenadas, mode, adminIds, radiusKm o limit invalidos")
    })
    @GetMapping("/routes/compare")
    public StoreRouteComparisonDTO compare(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) List<Long> adminIds,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String mode) {
        return storeRouteService.compare(lat, lng, adminIds, radiusKm, limit, mode);
    }

    @Operation(
            summary = "Ruta por varias tiendas en el orden optimo",
            description = "Publico. Problema del viajante con OSRM /trip: adminIds=1,2,3 (1..12) y el origen lat/lng; "
                    + "devuelve las paradas en el orden que menos tarda, con tramo y acumulado de cada una, totales y "
                    + "geometry (GeoJSON [lng, lat]) del recorrido completo. roundTrip default true (vuelve al origen). "
                    + "Ida sin regreso: roundTrip=false (OSRM elige donde terminar) o endAdminId=N (termina en esa tienda)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Recorrido"),
            @ApiResponse(responseCode = "400", description = "Coordenadas, mode o adminIds invalidos; endAdminId con roundTrip=true"),
            @ApiResponse(responseCode = "404", description = "Alguna tienda no existe o no tiene ubicacion (las lista)"),
            @ApiResponse(responseCode = "422", description = "No hay camino por calles que pase por todas"),
            @ApiResponse(responseCode = "503", description = "El servicio de rutas (OSRM) no respondio")
    })
    @GetMapping("/routes/trip")
    public StoreTripDTO trip(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) List<Long> adminIds,
            @RequestParam(required = false) Boolean roundTrip,
            @RequestParam(required = false) Long endAdminId,
            @RequestParam(required = false) String mode) {
        return storeRouteService.trip(lat, lng, adminIds, roundTrip, endAdminId, mode);
    }
}
