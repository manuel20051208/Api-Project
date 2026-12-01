package com.apiproject.services.auth;

import com.apiproject.entities.auth.PasswordResetToken;
import com.apiproject.events.PasswordResetRequestedEvent;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.auth.PasswordResetTokenRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.projection.ResetAccountProjection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * "Olvide mi contrasena" para admins y clientes.
 * <ol>
 *   <li>{@link #requestReset}: por cada cuenta con ese email crea un token (solo el hash en BD)
 *       y, tras el commit, se manda el enlace por correo. Nunca dice si el email existe.</li>
 *   <li>{@link #resetPassword}: canjea el token (una vez, antes de vencer), cambia la contrasena,
 *       invalida los demas enlaces de la cuenta y cierra todas sus sesiones (refresh tokens).</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    public static final int MIN_PASSWORD_LENGTH = 8;
    /** BCrypt solo usa los primeros 72 bytes (y Spring rechaza mas). */
    public static final int MAX_PASSWORD_BYTES = 72;
    /** Maximo de solicitudes por cuenta en la ventana: frena el spam de correos a una victima. */
    static final int MAX_REQUESTS_PER_WINDOW = 3;
    static final Duration REQUEST_WINDOW = Duration.ofMinutes(15);

    private static final SecureRandom RANDOM = new SecureRandom();
    static final String INVALID_LINK = "El enlace no es valido o ya vencio. Pide uno nuevo.";

    private final PasswordResetTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final ClientRepository clientRepository;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.password-reset.url:http://localhost:3000/reset-password}")
    private String resetUrl;

    @Value("${app.password-reset.ttl-minutes:30}")
    private long ttlMinutes;

    /** Enlace emitido (el raw solo existe aqui y en el correo). Publico para los tests. */
    public record IssuedReset(String rawToken, String email, String name, String accountType, Long userId) {
        @Override
        public String toString() {
            return "IssuedReset[" + accountType + " " + userId + "]";
        }
    }

    /**
     * Paso 1. Email vacio = 400 (error del formulario); email inexistente = mismo resultado
     * que uno valido. El correo sale despues del commit (ver PasswordResetMailListener).
     */
    @Transactional
    public void requestReset(String email) {
        Duration validity = Duration.ofMinutes(ttlMinutes);
        for (IssuedReset issued : createResetTokens(email)) {
            eventPublisher.publishEvent(new PasswordResetRequestedEvent(
                    issued.email(), issued.name(), buildLink(issued.rawToken()), validity));
        }
    }

    /** Crea los tokens sin mandar correos. Lo usa requestReset; los tests lo llaman directo. */
    @Transactional
    public List<IssuedReset> createResetTokens(String email) {
        if (!StringUtils.hasText(email)) {
            throw new ResponseStatusException(BAD_REQUEST, "El email es obligatorio");
        }
        String normalized = email.trim();
        LocalDateTime now = LocalDateTime.now();
        List<IssuedReset> issued = new ArrayList<>();

        for (ResetAccountProjection account : tokenRepository.findAccountsByEmail(normalized)) {
            long recent = tokenRepository.countCreatedSince(account.getId(), account.getAccountType(),
                    now.minus(REQUEST_WINDOW));
            if (recent >= MAX_REQUESTS_PER_WINDOW) {
                log.warn("Limite de solicitudes de restablecimiento para {} {}", account.getAccountType(), account.getId());
                continue; // silencioso: la respuesta es la misma
            }
            String raw = newRawToken();
            PasswordResetToken token = new PasswordResetToken();
            token.setTokenHash(hash(raw));
            token.setUserId(account.getId());
            token.setAccountType(account.getAccountType());
            token.setCreatedAt(now);
            token.setExpiresAt(now.plusMinutes(ttlMinutes));
            tokenRepository.save(token);
            issued.add(new IssuedReset(raw, account.getEmail(), account.getName(), account.getAccountType(), account.getId()));
        }
        return issued;
    }

    /** Paso 2. Token invalido, usado o vencido = 400 con el mismo mensaje (no se distingue cual). */
    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        if (!StringUtils.hasText(rawToken)) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
        }
        validateNewPassword(newPassword);

        PasswordResetToken token = tokenRepository.lockByHash(hash(rawToken.trim()))
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, INVALID_LINK));
        LocalDateTime now = LocalDateTime.now();
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(now)) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
        }

        String encoded = passwordEncoder.encode(newPassword);
        if (RefreshTokenService.ADMIN.equals(token.getAccountType())) {
            if (!userRepository.existsById(token.getUserId())) {
                throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
            }
            userRepository.updatePasswordById(token.getUserId(), encoded);
        } else {
            if (!clientRepository.existsById(token.getUserId())) {
                throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
            }
            clientRepository.updatePasswordById(token.getUserId(), encoded);
        }

        // este y cualquier otro enlace pendiente de la cuenta quedan inservibles
        tokenRepository.markAllUsed(token.getUserId(), token.getAccountType(), now);
        // quien tuviera una sesion abierta (p.ej. quien robo la contrasena) la pierde
        refreshTokenService.revokeAll(token.getUserId(), token.getAccountType());
    }

    /** Limpieza diaria de tokens vencidos (3:40 am). */
    @Scheduled(cron = "0 40 3 * * *")
    @Transactional
    public void purgeExpired() {
        int deleted = tokenRepository.deleteExpiredBefore(LocalDateTime.now());
        log.info("Limpieza de tokens de restablecimiento vencidos: {}", deleted);
    }

    // ================= Helpers =================

    static void validateNewPassword(String newPassword) {
        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "La nueva contrasena debe tener al menos " + MIN_PASSWORD_LENGTH + " caracteres");
        }
        if (newPassword.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "La nueva contrasena no puede ser solo espacios");
        }
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "La nueva contrasena no puede superar " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    private String buildLink(String rawToken) {
        return UriComponentsBuilder.fromUriString(resetUrl)
                .queryParam("token", rawToken)
                .build()
                .toUriString();
    }

    private static String newRawToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); // seguro en URL, sin escapar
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
