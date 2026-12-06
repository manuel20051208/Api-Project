package com.apiproject.DTOs.Admin;

/** Recibimos el nuevo limite de usos de un cupon ya asignado a un cliente. */
public record CuponAssignmentUpdateRequestDTO(
        Integer usageLimit
) {
}