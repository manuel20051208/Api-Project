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

/** Consultamos códigos de recuperación de contraseña para validar su estado antes de usarlos. */
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    /**
     * Codigo vigente de la cuenta (pedir uno nuevo invalida los anteriores, asi que hay a lo sumo uno).
     * LOCK: dos intentos simultaneos no usan el mismo codigo ni se saltan el conteo de fallos.
     */
    @Query(value = """
            SELECT * FROM password_reset_tokens
            WHERE account_type = :accountType AND user_id = :userId AND used_at IS NULL
              AND expires_at > :now AND attempts < :maxAttempts
            ORDER BY created_at DESC LIMIT 1 FOR UPDATE
            """, nativeQuery = true)
    Optional<PasswordResetToken> lockActive(@Param("userId") Long userId, @Param("accountType") String accountType,
                                            @Param("now") LocalDateTime now, @Param("maxAttempts") int maxAttempts);

    /** Fallos de la cuenta desde :since sumando todos sus codigos (tope diario). */
    @Query(value = """
            SELECT COALESCE(SUM(attempts), 0) FROM password_reset_tokens
            WHERE account_type = :accountType AND user_id = :userId AND created_at >= :since
            """, nativeQuery = true)
    long sumAttemptsSince(@Param("userId") Long userId, @Param("accountType") String accountType,
                          @Param("since") LocalDateTime since);

    // Devolvemos una unidad cuando se revierte un canje de cantidad limitada.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE password_reset_tokens SET attempts = attempts + 1 WHERE id = :id", nativeQuery = true)
    int incrementAttempts(@Param("id") Long id);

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

    // Limpiamos registros que ya no sirven para que no sigan apareciendo en consultas.
    @Modifying
    @Query(value = "DELETE FROM password_reset_tokens WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
