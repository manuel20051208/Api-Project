package com.apiproject.services.auth;

import com.apiproject.config.CacheConstants;
import com.apiproject.repositories.auth.RevokedAccessTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Lista negra de access tokens (por jti) para que el logout corte el JWT antes de que expire.
 * El filtro consulta isRevoked en cada request autenticada: va cacheado y, si la entrada se
 * expulsa del cache, se vuelve a leer de la BD (nunca da un falso "no revocado").
 */
@Service
@RequiredArgsConstructor
public class AccessTokenDenylistService {

    private final RevokedAccessTokenRepository revokedAccessTokenRepository;

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.REVOKED_ACCESS_TOKENS, key = "#jti")
    // Consultamos si el access token ya fue revocado antes de aceptar otra peticion.
    public boolean isRevoked(String jti) {
        return revokedAccessTokenRepository.existsById(jti);
    }

    /** Revoca el token hasta su expiracion natural; deja el cache en true al instante. */
    @Transactional
    @CachePut(value = CacheConstants.REVOKED_ACCESS_TOKENS, key = "#jti")
    public boolean revoke(String jti, Instant expiresAt) {
        revokedAccessTokenRepository.insertIfAbsent(jti, LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()));
        return true;
    }
}
