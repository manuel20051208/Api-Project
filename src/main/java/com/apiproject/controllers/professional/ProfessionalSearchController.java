package com.apiproject.controllers.professional;

import com.apiproject.DTOs.Professional.NearbyProfessionalSearchResponseDTO;
import com.apiproject.services.search.NearbyProfessionalSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Consulta publica de profesionales independientes cerca del cliente. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/professionals")
public class ProfessionalSearchController {
    private final NearbyProfessionalSearchService service;

    // Busca negocios de servicios dentro del radio; q es opcional (sin texto trae todos los cercanos).
    @GetMapping("/nearby")
    public NearbyProfessionalSearchResponseDTO nearby(@RequestParam(required = false) String q,
                                                        @RequestParam(required = false) Double lat,
                                                        @RequestParam(required = false) Double lng,
                                                        @RequestParam(required = false) Double radiusKm,
                                                        @RequestParam(required = false) Integer limit,
                                                        @RequestParam(required = false) String category,
                                                        @RequestParam(required = false) Boolean availableOnly,
                                                        @RequestParam(required = false) Double minRating) {
        return service.search(q, lat, lng, radiusKm, limit, category, availableOnly, minRating);
    }
}
