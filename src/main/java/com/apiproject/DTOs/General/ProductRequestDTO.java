package com.apiproject.DTOs.General;

import java.math.BigDecimal;

/**
 * Body de POST /api/product/saveProduct y PUT /api/product/update/{id}.
 * Solo los campos que el admin puede editar: el dueño sale del token, el id de la ruta
 * y active no se toca aqui (el borrado suave es /deleteSafe). Campos extra del front
 * (userAdmin, images, active...) se ignoran.
 * En update, un campo null deja el valor actual (salvo description, que se reemplaza).
 */
public record ProductRequestDTO(
        String name,
        BigDecimal price,
        Integer stock,
        String category,
        String description
) {
}
