package com.apiproject.DTOs.Admin;

/**
 * Body de PUT /api/user/location. latitude (-90..90) y longitude (-180..180) obligatorias,
 * en grados decimales (WGS84, lo que devuelve navigator.geolocation o un mapa); se guardan
 * con 6 decimales. address es opcional (texto para mostrar, max 255).
 */
public record UpdateStoreLocationRequestDTO(
        Double latitude,
        Double longitude,
        String address
) {
}
