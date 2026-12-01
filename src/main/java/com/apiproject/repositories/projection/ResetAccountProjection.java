package com.apiproject.repositories.projection;

/** Cuenta (admin o cliente) que pidio restablecer la contrasena. */
public interface ResetAccountProjection {
    Long getId();
    String getName();
    String getEmail();
    /** ADMIN | CLIENT */
    String getAccountType();
}
