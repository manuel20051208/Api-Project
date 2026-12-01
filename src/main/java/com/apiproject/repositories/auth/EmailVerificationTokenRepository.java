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

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    /** LOCK: dos clics simultaneos en el mismo enlace no lo usan los dos. */
    @Query(value = "SELECT * FROM email_verification_tokens WHERE token_hash = :hash FOR UPDATE", nativeQuery = true)
    Optional<EmailVerificationToken> lockByHash(@Param("hash") String hash);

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

    @Modifying
    @Query(value = "DELETE FROM email_verification_tokens WHERE expires_at < :cutoff", nativeQuery = true)
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
