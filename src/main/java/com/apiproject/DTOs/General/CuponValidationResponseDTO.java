package com.apiproject.DTOs.General;

import java.math.BigDecimal;

/** Devolvemos si el cupon se puede usar y el motivo cuando no aplica. */
public record CuponValidationResponseDTO(
        boolean valid,
        String message,
        BigDecimal discount,
        Long cuponId
) {
    public static CuponValidationResponseDTO invalid(String message) {
        return new CuponValidationResponseDTO(false, message, null, null);
    }
}
