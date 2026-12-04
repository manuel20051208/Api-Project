package com.apiproject.DTOs.Professional;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Body opcional de accept / reject / cancel: precio acordado (solo accept) y nota para la otra parte. */
public record HireDecisionDTO(
        @DecimalMin("0") BigDecimal agreedPrice,
        @Size(max = 500) String note
) {}
