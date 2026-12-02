package com.apiproject.DTOs.Admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body de POST /api/user/mcp-keys: un nombre para reconocer la key (p. ej. "Claude Code del portatil"). */
public record McpApiKeyCreateRequestDTO(
        @NotBlank(message = "name es obligatorio")
        @Size(max = 100, message = "name admite maximo 100 caracteres")
        String name
) { }
