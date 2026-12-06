package com.apiproject.repositories.projection;

/** Recibimos los datos mínimos del cliente para iniciar sesión sin cargar la entidad completa. */
public interface ClientLoginProjection {
    Long getId();
    String getUserName();
    String getPassword();
    String getFullName();
    String getEmail();
    Long getPhone();
}