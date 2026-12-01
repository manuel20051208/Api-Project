package com.apiproject.repositories.auth;

import com.apiproject.entities.auth.RevokedAccessToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface RevokedAccessTokenRepository extends JpaRepository<RevokedAccessToken, String> {

    /** Idempotente: hacer logout dos veces con el mismo token no falla. */
    @Modifying
    @Query(value = """
            INSERT INTO revoked_access_tokens (jti, expires_at) VALUES (:jti, :expiresAt)
            ON CONFLICT (jti) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("jti") String jti, @Param("expiresAt") LocalDateTime expiresAt);

    @Modifying
    @Query(value = "DELETE FROM revoked_access_tokens WHERE expires_at < :now", nativeQuery = true)
    int deleteExpiredBefore(@Param("now") LocalDateTime now);
}
