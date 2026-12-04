package com.apiproject.events;

/**
 * El perfil de un profesional (o uno de sus servicios) se creo, edito o desactivo: hay que recalcular
 * (o borrar) su embedding de busqueda. Se publica dentro de la transaccion; lo escucha el indexador
 * de profesionales despues del commit.
 */
public record ProfessionalContentChangedEvent(Long profileId) {
}
