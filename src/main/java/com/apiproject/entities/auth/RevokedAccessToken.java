package com.apiproject.entities.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Access token (JWT) revocado por logout: queda en lista negra hasta su expiracion natural. */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Entity
@Table(name = "revoked_access_tokens")
public class RevokedAccessToken {
    @Id
    @Column(length = 36)
    private String jti;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}
