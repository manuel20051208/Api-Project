package com.apiproject.DTOs.Admin;

import java.time.LocalDateTime;

/** Una key en la lista: nunca trae la key, solo el prefijo para reconocerla. */
public record McpApiKeyResponseDTO(
        Long id,
        String name,
        String prefix,
        LocalDateTime createdAt,
        LocalDateTime lastUsedAt
) { }
