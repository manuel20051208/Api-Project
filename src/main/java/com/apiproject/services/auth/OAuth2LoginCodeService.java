package com.apiproject.services.auth;

import com.apiproject.DTOs.Auth.RefreshResponseDTO;
import com.apiproject.entities.auth.OAuth2LoginCode;
import com.apiproject.repositories.auth.OAuth2LoginCodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/**
 * Login con Google sin poner el refresh token en la URL: el OAuth2SuccessHandler emite un codigo
 * de un solo uso (60 s) y el front lo canjea por access token + refresh token, igual que el login
 * con contrasena. Codigo invalido, usado o vencido = 401 con el mismo mensaje.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OAuth2LoginCodeService {

    static final String INVALID = "Codigo de inicio de sesion invalido o vencido";

    private final OAuth2LoginCodeRepository codeRepository;
    private final RefreshTokenService refreshTokenService;

    @Value("${app.oauth2.login-code-ttl-seconds:60}")
    private long ttlSeconds;

    /** Crea el codigo y devuelve su valor (en BD solo queda el hash). */
    @Transactional
    public String issue(Long userId, String accountType) {
        String raw = OpaqueTokens.newRawToken();
        LocalDateTime now = LocalDateTime.now();
        OAuth2LoginCode code = new OAuth2LoginCode();
        code.setCodeHash(OpaqueTokens.sha256(raw));
        code.setUserId(userId);
        code.setAccountType(accountType);
        code.setCreatedAt(now);
        code.setExpiresAt(now.plusSeconds(ttlSeconds));
        codeRepository.save(code);
        return raw;
    }

    /** Canjea el codigo (una vez) por una sesion nueva. */
    @Transactional
    public RefreshResponseDTO exchange(String rawCode) {
        if (!StringUtils.hasText(rawCode)) {
            throw new ResponseStatusException(UNAUTHORIZED, INVALID);
        }
        OAuth2LoginCode code = codeRepository.lockByHash(OpaqueTokens.sha256(rawCode.trim()))
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, INVALID));
        LocalDateTime now = LocalDateTime.now();
        if (code.getUsedAt() != null || code.getExpiresAt().isBefore(now)) {
            throw new ResponseStatusException(UNAUTHORIZED, INVALID);
        }
        code.setUsedAt(now);
        return refreshTokenService.startSession(code.getUserId(), code.getAccountType());
    }

    /** Limpieza diaria de codigos vencidos (3:50 am). */
    @Scheduled(cron = "0 50 3 * * *")
    @Transactional
    public void purgeExpired() {
        int deleted = codeRepository.deleteExpiredBefore(LocalDateTime.now());
        log.info("Limpieza de codigos de login OAuth2 vencidos: {}", deleted);
    }
}
