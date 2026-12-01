package com.apiproject.entities.auth;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Codigo de un solo uso que el front canjea por la sesion tras el login con Google. Solo el hash. */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Entity
@Table(name = "oauth2_login_codes")
public class OAuth2LoginCode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code_hash", nullable = false, length = 64, unique = true)
    private String codeHash;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** ADMIN | CLIENT (ids de tablas distintas: users / clients). */
    @Column(name = "account_type", nullable = false, length = 10)
    private String accountType;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;
}
