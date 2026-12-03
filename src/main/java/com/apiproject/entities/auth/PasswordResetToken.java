package com.apiproject.entities.auth;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Token de "olvide mi contrasena". Solo se guarda el hash; el valor real va en el correo. */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** SHA-256 de accountType:userId:codigo (ver OneTimeCodes). No es unico: se busca por cuenta. */
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** ADMIN | CLIENT (ids de tablas distintas: users / clients). */
    @Column(name = "account_type", nullable = false, length = 10)
    private String accountType;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** Intentos fallidos con este codigo (muere a los OneTimeCodes.MAX_ATTEMPTS_PER_CODE). */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "used_at")
    private LocalDateTime usedAt;
}
