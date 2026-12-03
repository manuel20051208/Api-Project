package com.apiproject.events;

/**
 * Un producto se creo, se edito o se dio de baja: hay que recalcular (o borrar) su embedding de
 * busqueda. Lo escucha {@code ProductEmbeddingListener} despues del commit.
 *
 * @param productType NEW o SECOND_HAND (ver ProductSearchHitDTO)
 */
public record ProductContentChangedEvent(String productType, Long productId) {
}
