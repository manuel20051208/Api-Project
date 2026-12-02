package com.apiproject.DTOs.Admin;

import java.time.LocalDateTime;

/** Respuesta de crear una key: la UNICA vez que viaja {@code key} completa. */
public record McpApiKeyCreatedResponseDTO(
        Long id,
        String name,
        String prefix,
        String key,
        LocalDateTime createdAt
) { }
