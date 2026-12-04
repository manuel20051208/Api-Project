package com.apiproject.DTOs.Professional;

import java.util.List;

/** mode: HYBRID (pgvector + texto) o TEXT (sin pgvector / sin proveedor de embeddings). */
public record NearbyProfessionalSearchResponseDTO(String query, String mode, List<NearbyProfessionalDTO> results) {}
