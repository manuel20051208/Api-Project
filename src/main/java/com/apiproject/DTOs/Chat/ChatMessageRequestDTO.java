package com.apiproject.DTOs.Chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatMessageRequestDTO(
        @NotBlank @Size(max = 2000) String body
) {
}
