package com.apiproject.repositories.auth;

import com.apiproject.entities.auth.OAuth2LoginCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/** Consultamos códigos temporales de Google para validar su estado antes de usarlos. */
public interface OAuth2LoginCodeRepository extends JpaRepository<OAuth2LoginCode, Long> {

    /** LOCK: dos canjes simultaneos del mismo codigo no pueden ganar los dos. */
    @Query(value = "SELECT * FROM oauth2_login_codes WHERE code_hash = :hash FOR UPDATE", nativeQuery = true)
    Optional<OAuth2LoginCode> lockByHash(@Param("hash") String hash);

    // Limpiamos registros que ya no sirven para que no sigan apareciendo en consultas.
    @Modifying
    @Query(value = "DELETE FROM oauth2_login_codes WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
