package com.apiproject.services.auth;

import com.apiproject.entities.auth.EmailVerificationToken;
import com.apiproject.events.EmailVerificationRequestedEvent;
import com.apiproject.repositories.auth.EmailVerificationTokenRepository;
import com.apiproject.repositories.projection.ResetAccountProjection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;

/**
 * Verificacion de email obligatoria para iniciar sesion (admins y clientes).
 * <ul>
 *   <li>{@link #sendVerification}: al registrarse o cambiar de correo; crea un token (solo el
 *       hash en BD) y, tras el commit, manda el enlace.</li>
 *   <li>{@link #verify}: canjea el enlace (una vez, antes de vencer, y solo si la cuenta sigue
 *       teniendo ese correo) y marca la cuenta verificada.</li>
 *   <li>{@link #resend}: reenvia a cuentas sin verificar; nunca dice si el email existe.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    /** Reenvios por cuenta en la ventana (el registro cuenta como uno). */
    static final int MAX_REQUESTS_PER_WINDOW = 3;
    static final Duration REQUEST_WINDOW = Duration.ofMinutes(15);
    static final String INVALID_LINK = "El enlace de verificacion no es valido o ya vencio. Pide uno nuevo.";
    public static final String NOT_VERIFIED = "Debes verificar tu correo antes de iniciar sesion. Revisa tu bandeja o pide un nuevo enlace.";

    private final EmailVerificationTokenRepository tokenRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.email-verification.url:http://localhost:3000/verify-email}")
    private String verifyUrl;

    @Value("${app.email-verification.ttl-hours:24}")
    private long ttlHours;

    /** Login de una cuenta con contrasena correcta pero sin verificar = 403 (el front lo distingue del 401). */
    public static void requireVerified(boolean emailVerified) {
        if (!emailVerified) {
            throw new ResponseStatusException(FORBIDDEN, NOT_VERIFIED);
        }
    }

    /** Crea el token y programa el correo (sale despues del commit). Devuelve el token en claro (tests). */
    @Transactional
    public String sendVerification(Long userId, String accountType, String email, String name) {
        String raw = OpaqueTokens.newRawToken();
        LocalDateTime now = LocalDateTime.now();
        EmailVerificationToken token = new EmailVerificationToken();
        token.setTokenHash(OpaqueTokens.sha256(raw));
        token.setUserId(userId);
        token.setAccountType(accountType);
        token.setEmail(email);
        token.setCreatedAt(now);
        token.setExpiresAt(now.plusHours(ttlHours));
        tokenRepository.save(token);
        eventPublisher.publishEvent(new EmailVerificationRequestedEvent(
                email, name, buildLink(raw), Duration.ofHours(ttlHours)));
        return raw;
    }

    /** Enlace invalido, usado, vencido o de un correo que la cuenta ya no tiene = 400 con el mismo mensaje. */
    @Transactional
    public void verify(String rawToken) {
        if (!StringUtils.hasText(rawToken)) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
        }
        EmailVerificationToken token = tokenRepository.lockByHash(OpaqueTokens.sha256(rawToken.trim()))
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, INVALID_LINK));
        LocalDateTime now = LocalDateTime.now();
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(now)) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
        }
        int updated = RefreshTokenService.ADMIN.equals(token.getAccountType())
                ? tokenRepository.verifyAdmin(token.getUserId(), token.getEmail())
                : tokenRepository.verifyClient(token.getUserId(), token.getEmail());
        if (updated == 0) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_LINK);
        }
        tokenRepository.markAllUsed(token.getUserId(), token.getAccountType(), now);
    }

    /** Reenvio publico: email vacio = 400; inexistente, ya verificado o con limite = mismo resultado. */
    @Transactional
    public void resend(String email) {
        if (!StringUtils.hasText(email)) {
            throw new ResponseStatusException(BAD_REQUEST, "El email es obligatorio");
        }
        LocalDateTime now = LocalDateTime.now();
        for (ResetAccountProjection account : tokenRepository.findUnverifiedAccountsByEmail(email.trim())) {
            long recent = tokenRepository.countCreatedSince(account.getId(), account.getAccountType(),
                    now.minus(REQUEST_WINDOW));
            if (recent >= MAX_REQUESTS_PER_WINDOW) {
                log.warn("Limite de reenvios de verificacion para {} {}", account.getAccountType(), account.getId());
                continue;
            }
            sendVerification(account.getId(), account.getAccountType(), account.getEmail(), account.getName());
        }
    }

    /** Limpieza diaria de tokens vencidos (4:00 am). */
    @Scheduled(cron = "0 0 4 * * *")
    @Transactional
    public void purgeExpired() {
        int deleted = tokenRepository.deleteExpiredBefore(LocalDateTime.now());
        log.info("Limpieza de tokens de verificacion vencidos: {}", deleted);
    }

    private String buildLink(String rawToken) {
        return UriComponentsBuilder.fromUriString(verifyUrl)
                .queryParam("token", rawToken)
                .build()
                .toUriString();
    }
}
