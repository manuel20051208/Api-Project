package com.apiproject.repositories.auth;

import com.apiproject.entities.auth.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/** Consultamos tokens de renovación para validar su estado antes de usarlos. */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /** LOCK: dos /refresh simultaneos con el mismo token no pueden rotarlo los dos. */
    @Query(value = "SELECT * FROM refresh_tokens WHERE token_hash = :hash FOR UPDATE", nativeQuery = true)
    Optional<RefreshToken> lockByHash(@Param("hash") String hash);

    // flush + clear: un UPDATE nativo no toca las entidades ya cargadas en el contexto; sin esto
    // un token leido antes en la misma transaccion seguiria pareciendo vigente.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE refresh_tokens SET revoked_at = :now
            WHERE account_type = :accountType AND user_id = :userId AND revoked_at IS NULL
            """, nativeQuery = true)
    int revokeAllActive(@Param("userId") Long userId, @Param("accountType") String accountType,
                        @Param("now") LocalDateTime now);

    // Limpiamos registros que ya no sirven para que no sigan apareciendo en consultas.
    @Modifying
    @Query(value = "DELETE FROM refresh_tokens WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
