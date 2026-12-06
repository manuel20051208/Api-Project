package com.apiproject.DTOs.Admin;

import java.util.List;

/** Recibimos el cliente, el cupon y el limite de usos para asignarle un cupon. */
public record CuponAssignmentRequestDTO(
        Long cuponId,
        List<Long> clientIds,
        boolean assignToAll,
        Integer usageLimit
) {
}
