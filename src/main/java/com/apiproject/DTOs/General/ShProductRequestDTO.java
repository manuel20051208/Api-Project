package com.apiproject.DTOs.General;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Body de POST /api/sh-product/saveShProduct y PUT /api/sh-product/update/{id}.
 * Solo los campos que el admin puede editar: el dueño sale del token, el id de la ruta
 * y active no se toca aqui (nace activo; el borrado suave es /deleteSafe). Campos extra
 * del front (active, userAdmin, images...) se ignoran.
 * En update, un campo null deja el valor actual (salvo description, que se reemplaza).
 */
public record ShProductRequestDTO(
        String name,
        BigDecimal price,
        Integer stock,
        String category,
        String description,
        LocalDateTime timeOfUse,
        Long levelOfSecondHandProduct
) {
}
