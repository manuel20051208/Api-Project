package com.apiproject.DTOs.Admin;

import java.math.BigDecimal;

/** Recibimos los datos del servicio que una tienda o profesional quiere ofrecer. */
public record ServiceRequestDTO(
        String nameOfService,
        BigDecimal valueOfService,
        String descriptionOfService,
        /** HOUR | JOB | VISIT (opcional, default JOB) */
        String priceUnit
) {
}
