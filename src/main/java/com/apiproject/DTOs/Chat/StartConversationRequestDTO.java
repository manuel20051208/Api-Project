package com.apiproject.DTOs.Chat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * El cliente abre (o recupera) el chat con una tienda. productId opcional = producto de esa tienda por
 * el que pregunta; message opcional = primer mensaje.
 */
public record StartConversationRequestDTO(
        @NotNull Long adminId,
        Long productId,
        @Size(max = 2000) String message
) {
}
