package com.apiproject.repositories.auth;

import com.apiproject.entities.auth.PasswordResetToken;
import com.apiproject.repositories.projection.ResetAccountProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    /** LOCK: dos resets simultaneos con el mismo token no pueden usarlo los dos. */
    @Query(value = "SELECT * FROM password_reset_tokens WHERE token_hash = :hash FOR UPDATE", nativeQuery = true)
    Optional<PasswordResetToken> lockByHash(@Param("hash") String hash);

    /**
     * Cuentas con ese email (sin distinguir mayusculas). Un mismo correo puede ser admin y
     * cliente a la vez: se manda un enlace por cada cuenta.
     */
    @Query(value = """
            SELECT id, full_name AS name, email, 'ADMIN' AS account_type FROM users
            WHERE LOWER(email) = LOWER(:email)
            UNION ALL
            SELECT id, full_name AS name, email, 'CLIENT' AS account_type FROM clients
            WHERE LOWER(email) = LOWER(:email)
            """, nativeQuery = true)
    List<ResetAccountProjection> findAccountsByEmail(@Param("email") String email);

    @Query(value = """
            SELECT COUNT(*) FROM password_reset_tokens
            WHERE account_type = :accountType AND user_id = :userId AND created_at >= :since
            """, nativeQuery = true)
    long countCreatedSince(@Param("userId") Long userId, @Param("accountType") String accountType,
                           @Param("since") LocalDateTime since);

    /** Usar un token invalida todos los pendientes de la cuenta (enlaces viejos del mismo correo). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE password_reset_tokens SET used_at = :now
            WHERE account_type = :accountType AND user_id = :userId AND used_at IS NULL
            """, nativeQuery = true)
    int markAllUsed(@Param("userId") Long userId, @Param("accountType") String accountType,
                    @Param("now") LocalDateTime now);

    @Modifying
    @Query(value = "DELETE FROM password_reset_tokens WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
