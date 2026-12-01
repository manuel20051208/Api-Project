package com.apiproject.services.auth;

import com.apiproject.DTOs.Auth.RefreshResponseDTO;
import com.apiproject.entities.auth.RefreshToken;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.auth.RefreshTokenRepository;
import com.apiproject.repositories.auth.RevokedAccessTokenRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.security.JwtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/**
 * Refresh tokens opacos con rotacion: cada /refresh revoca el usado y entrega uno nuevo
 * junto con un access token nuevo. Reusar un refresh ya revocado indica robo -> se cierran
 * todas las sesiones de ese usuario.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    public static final String ADMIN = "ADMIN";
    public static final String CLIENT = "CLIENT";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String INVALID = "Refresh token invalido o vencido";

    private final RefreshTokenRepository refreshTokenRepository;
    private final RevokedAccessTokenRepository revokedAccessTokenRepository;
    private final UserRepository userRepository;
    private final ClientRepository clientRepository;
    private final JwtService jwtService;

    @Value("${jwt.refresh-expiration-ms:2592000000}") // 30 dias
    private long refreshExpirationMs;

    /** Crea una sesion nueva (login/registro) y devuelve el valor del refresh token (no se guarda). */
    @Transactional
    public String issue(Long userId, String accountType) {
        String raw = newRawToken();
        LocalDateTime now = LocalDateTime.now();
        RefreshToken token = new RefreshToken();
        token.setTokenHash(hash(raw));
        token.setUserId(userId);
        token.setAccountType(accountType);
        token.setCreatedAt(now);
        token.setExpiresAt(now.plusNanos(refreshExpirationMs * 1_000_000));
        refreshTokenRepository.save(token);
        return raw;
    }

    /**
     * Rota el refresh token. noRollbackFor: si se detecta reuso, la revocacion masiva tiene
     * que quedar guardada aunque la respuesta sea 401.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public RefreshResponseDTO refresh(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw new ResponseStatusException(UNAUTHORIZED, INVALID);
        }
        RefreshToken current = refreshTokenRepository.lockByHash(hash(rawRefreshToken.trim()))
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, INVALID));
        LocalDateTime now = LocalDateTime.now();

        if (current.getRevokedAt() != null) {
            int revoked = refreshTokenRepository.revokeAllActive(current.getUserId(), current.getAccountType(), now);
            log.warn("Reuso de refresh token revocado -> se cierran {} sesiones de {} {}",
                    revoked, current.getAccountType(), current.getUserId());
            throw new ResponseStatusException(UNAUTHORIZED, INVALID);
        }
        if (current.getExpiresAt().isBefore(now)) {
            throw new ResponseStatusException(UNAUTHORIZED, INVALID);
        }

        String accessToken = generateAccessToken(current.getUserId(), current.getAccountType());
        current.setRevokedAt(now);
        String newRefresh = issue(current.getUserId(), current.getAccountType());
        return new RefreshResponseDTO(accessToken, newRefresh, current.getAccountType(), jwtService.getExpirationMs());
    }

    /** Logout de esta sesion: revoca el refresh token si es del usuario (si no, no hace nada). */
    @Transactional
    public void revoke(String rawRefreshToken, Long userId, String accountType) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return;
        }
        refreshTokenRepository.lockByHash(hash(rawRefreshToken.trim()))
                .filter(t -> t.getUserId().equals(userId) && t.getAccountType().equals(accountType))
                .filter(t -> t.getRevokedAt() == null)
                .ifPresent(t -> t.setRevokedAt(LocalDateTime.now()));
    }

    /** Cierra todas las sesiones (logout-all, cambio de contrasena). Devuelve cuantas cerro. */
    @Transactional(propagation = Propagation.REQUIRED)
    public int revokeAll(Long userId, String accountType) {
        return refreshTokenRepository.revokeAllActive(userId, accountType, LocalDateTime.now());
    }

    /** Limpieza diaria de filas vencidas (3:30 am). */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgeExpired() {
        LocalDateTime now = LocalDateTime.now();
        int refresh = refreshTokenRepository.deleteExpiredBefore(now);
        int access = revokedAccessTokenRepository.deleteExpiredBefore(now);
        log.info("Limpieza de tokens vencidos: {} refresh, {} access revocados", refresh, access);
    }

    // ================= Helpers =================

    private String generateAccessToken(Long userId, String accountType) {
        if (ADMIN.equals(accountType)) {
            var admin = userRepository.findById(userId)
                    .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, INVALID));
            return jwtService.generateAdminToken(admin.getId(), admin.getEmail(), ADMIN);
        }
        var client = clientRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, INVALID));
        return jwtService.generateClientToken(client.getId(), client.getEmail(), CLIENT);
    }

    private static String newRawToken() {
        byte[] bytes = new byte[32]; // 256 bits
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
