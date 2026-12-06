package com.apiproject.repositories.projection;

/** Recibimos el teléfono de la tienda para completar su ficha sin cargar la entidad completa. */
public interface StorePhoneProjection {
    Long getAdminId();
    Long getPhone();
}
