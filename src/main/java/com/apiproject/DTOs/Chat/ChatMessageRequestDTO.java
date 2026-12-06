package com.apiproject.DTOs.Chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Recibimos el texto que una de las partes manda en el chat. */
public record ChatMessageRequestDTO(
        @NotBlank @Size(max = 2000) String body
) {
}
