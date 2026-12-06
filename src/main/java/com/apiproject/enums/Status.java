package com.apiproject.enums;

/**
 * Estado de cada item de una venta (sale_items.state). HANGING es un item pendiente o a medias;
 * al cancelar pasa a CANCELLED y si se cancela toda la venta se devuelve el stock.
 */
public enum Status {
    COMPLETED,
    HANGING,
    CANCELLED
}