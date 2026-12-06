package com.apiproject.security;

import java.time.Instant;
import java.util.UUID;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;

/**
 * Firma y valida los JWT. El token lleva el id, el email (subject) y el tipo de cuenta,
 * mas un jti que sirve para revocarlo en el logout. La llave y la duracion salen de
 * jwt.secret.key y jwt.expiration-ms.
 */
@Service
public class JwtService {

    @Value("${jwt.secret.key}")
    private String secretKey;

    @Value("${jwt.expiration-ms}")
    private long expirationMs;

    private SecretKey getSigningKey() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("Configura jwt.secret.key con una llave Base64 de mínimo 32 bytes");
        }
        byte[] keyBytes = Base64.getDecoder().decode(secretKey.trim());
        return Keys.hmacShaKeyFor(keyBytes);
    }

    // Admin y cliente firman igual: lo unico que cambia es el accountType, que viaja como claim y
    // luego se convierte en el rol ROLE_ADMIN / ROLE_CLIENT.
    public String generateAdminToken(Long userId, String email, String accountType) {
        validateCredential(userId, email, accountType);
        Date now = new Date();
        Date expiration = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
                .subject(email)
                .claim("id", userId)
                .claim("accountType", accountType)
                .id(UUID.randomUUID().toString()) // jti: permite revocar este token en logout
                .issuedAt(now)
                .expiration(expiration)
                .signWith(getSigningKey())
                .compact();
    }

    public String generateClientToken(Long userId, String email, String accountType) {
        validateCredential(userId, email, accountType);
        Date now = new Date();
        Date expiration = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
                .subject(email)
                .claim("id", userId)
                .claim("accountType", accountType)
                .id(UUID.randomUUID().toString()) // jti: permite revocar este token en logout
                .issuedAt(now)
                .expiration(expiration)
                .signWith(getSigningKey())
                .compact();
    }

    public Optional<AuthenticatedUser> parseAuthenticatedUser(String token) {
        try {
            Claims claims = extractAllClaims(token);
            if (claims.getExpiration().before(new Date())) {
                return Optional.empty();
            }

            Number id = claims.get("id", Number.class);
            String subject = claims.getSubject();
            String accountType = claims.get("accountType", String.class);

            if (id == null || subject == null || accountType == null) {
                return Optional.empty();
            }

            return Optional.of(AuthenticatedUser.fromToken(id.longValue(), subject, accountType));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /** jti + expiracion de un JWT valido (firma y vigencia). Tokens viejos sin jti -> vacio. */
    public Optional<TokenMeta> parseTokenMeta(String token) {
        try {
            Claims claims = extractAllClaims(token);
            if (claims.getId() == null || claims.getExpiration() == null) {
                return Optional.empty();
            }
            return Optional.of(new TokenMeta(claims.getId(), claims.getExpiration().toInstant()));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public long getExpirationMs() {
        return expirationMs;
    }

    public record TokenMeta(String jti, Instant expiresAt) {
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private void validateCredential(Long userId, String email, String accountType) {
        if (userId == null || email == null || accountType == null)
            throw new JwtException("Invalid credential, try again");

        if (userId <= 0 || email.isBlank() || accountType.isBlank())
            throw new JwtException("Invalid credential, try again");
    }
}
