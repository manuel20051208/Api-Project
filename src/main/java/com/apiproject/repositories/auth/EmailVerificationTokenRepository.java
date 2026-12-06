package com.apiproject.repositories.auth;

import com.apiproject.entities.auth.EmailVerificationToken;
import com.apiproject.repositories.projection.ResetAccountProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Consultamos códigos de verificación de correo para validar su estado antes de usarlos. */
public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    /**
     * Codigo vigente de la cuenta (mandar uno nuevo invalida los anteriores, asi que hay a lo sumo uno).
     * LOCK: dos intentos simultaneos no usan el mismo codigo ni se saltan el conteo de fallos.
     */
    @Query(value = """
            SELECT * FROM email_verification_tokens
            WHERE account_type = :accountType AND user_id = :userId AND used_at IS NULL
              AND expires_at > :now AND attempts < :maxAttempts
            ORDER BY created_at DESC LIMIT 1 FOR UPDATE
            """, nativeQuery = true)
    Optional<EmailVerificationToken> lockActive(@Param("userId") Long userId, @Param("accountType") String accountType,
                                                @Param("now") LocalDateTime now, @Param("maxAttempts") int maxAttempts);

    /** Fallos de la cuenta desde :since sumando todos sus codigos (tope diario). */
    @Query(value = """
            SELECT COALESCE(SUM(attempts), 0) FROM email_verification_tokens
            WHERE account_type = :accountType AND user_id = :userId AND created_at >= :since
            """, nativeQuery = true)
    long sumAttemptsSince(@Param("userId") Long userId, @Param("accountType") String accountType,
                          @Param("since") LocalDateTime since);

    /**
     * Igual que markAllUsed pero SIN limpiar el contexto de persistencia: se llama al mandar un
     * codigo nuevo, a veces dentro de la transaccion que esta editando la cuenta (cambio de correo),
     * y limpiar desconectaria esa entidad.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE email_verification_tokens SET used_at = :now
            WHERE account_type = :accountType AND user_id = :userId AND used_at IS NULL
            """, nativeQuery = true)
    int invalidatePending(@Param("userId") Long userId, @Param("accountType") String accountType,
                          @Param("now") LocalDateTime now);

    // Devolvemos una unidad cuando se revierte un canje de cantidad limitada.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE email_verification_tokens SET attempts = attempts + 1 WHERE id = :id", nativeQuery = true)
    int incrementAttempts(@Param("id") Long id);

    /** Cuentas SIN verificar con ese email (sin distinguir mayusculas), para reenviar el enlace. */
    @Query(value = """
            SELECT id, full_name AS name, email, 'ADMIN' AS account_type FROM users
            WHERE LOWER(email) = LOWER(:email) AND email_verified = FALSE
            UNION ALL
            SELECT id, full_name AS name, email, 'CLIENT' AS account_type FROM clients
            WHERE LOWER(email) = LOWER(:email) AND email_verified = FALSE
            """, nativeQuery = true)
    List<ResetAccountProjection> findUnverifiedAccountsByEmail(@Param("email") String email);

    @Query(value = """
            SELECT COUNT(*) FROM email_verification_tokens
            WHERE account_type = :accountType AND user_id = :userId AND created_at >= :since
            """, nativeQuery = true)
    long countCreatedSince(@Param("userId") Long userId, @Param("accountType") String accountType,
                           @Param("since") LocalDateTime since);

    /** Marca verificado el admin solo si sigue teniendo el correo del enlace. Devuelve filas tocadas. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET email_verified = TRUE WHERE id = :userId AND LOWER(email) = LOWER(:email)",
            nativeQuery = true)
    int verifyAdmin(@Param("userId") Long userId, @Param("email") String email);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE clients SET email_verified = TRUE WHERE id = :userId AND LOWER(email) = LOWER(:email)",
            nativeQuery = true)
    int verifyClient(@Param("userId") Long userId, @Param("email") String email);

    /** Verificar invalida todos los enlaces pendientes de la cuenta. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE email_verification_tokens SET used_at = :now
            WHERE account_type = :accountType AND user_id = :userId AND used_at IS NULL
            """, nativeQuery = true)
    int markAllUsed(@Param("userId") Long userId, @Param("accountType") String accountType,
                    @Param("now") LocalDateTime now);

    // Limpiamos registros que ya no sirven para que no sigan apareciendo en consultas.
    @Modifying
    @Query(value = "DELETE FROM email_verification_tokens WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
