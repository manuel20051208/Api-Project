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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * "Olvide mi contrasena" para admins y clientes, con un codigo de 6 digitos (V24; antes era un
 * enlace con token, que el click-tracking del correo reescribia).
 * <ol>
 *   <li>{@link #requestReset}: por cada cuenta con ese email crea un codigo (solo el hash en BD),
 *       invalida los anteriores y, tras el commit, lo manda por correo. Nunca dice si el email existe.</li>
 *   <li>{@link #resetPassword}: email + codigo + contrasena nueva. Una vez, antes de vencer y con
 *       tope de intentos (ver {@link OneTimeCodes}); cambia la contrasena, invalida los demas
 *       codigos de la cuenta y cierra todas sus sesiones (refresh tokens).</li>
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

    static final String INVALID_CODE = "El codigo no es valido o ya vencio. Revisalo o pide uno nuevo.";

    private final PasswordResetTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final ClientRepository clientRepository;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.password-reset.ttl-minutes:30}")
    private long ttlMinutes;

    /** Codigo emitido (en claro solo existe aqui y en el correo). Publico para los tests. */
    public record IssuedReset(String code, String email, String name, String accountType, Long userId) {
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
        for (IssuedReset issued : createResetCodes(email)) {
            eventPublisher.publishEvent(new PasswordResetRequestedEvent(
                    issued.email(), issued.name(), issued.code(), validity));
        }
    }

    /** Crea los codigos sin mandar correos. Lo usa requestReset; los tests lo llaman directo. */
    @Transactional
    public List<IssuedReset> createResetCodes(String email) {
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
            // solo vale el ultimo codigo enviado
            tokenRepository.markAllUsed(account.getId(), account.getAccountType(), now);
            String code = OneTimeCodes.newCode();
            PasswordResetToken token = new PasswordResetToken();
            token.setTokenHash(OneTimeCodes.hash(account.getAccountType(), account.getId(), code));
            token.setUserId(account.getId());
            token.setAccountType(account.getAccountType());
            token.setCreatedAt(now);
            token.setExpiresAt(now.plusMinutes(ttlMinutes));
            tokenRepository.save(token);
            issued.add(new IssuedReset(code, account.getEmail(), account.getName(), account.getAccountType(), account.getId()));
        }
        return issued;
    }

    /**
     * Paso 2. Codigo mal escrito, equivocado, usado, vencido o agotado = 400 con el mismo mensaje
     * (no se distingue cual). Un fallo suma un intento aunque se responda 400 (noRollbackFor).
     * Si el mismo correo es admin y cliente, el codigo dice cual de las dos cuentas cambia.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void resetPassword(String email, String rawCode, String newPassword) {
        String code = OneTimeCodes.normalize(rawCode);
        if (!StringUtils.hasText(email) || code == null) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_CODE);
        }
        validateNewPassword(newPassword);

        LocalDateTime now = LocalDateTime.now();
        List<PasswordResetToken> candidates = new ArrayList<>();
        for (ResetAccountProjection account : tokenRepository.findAccountsByEmail(email.trim())) {
            if (tokenRepository.sumAttemptsSince(account.getId(), account.getAccountType(), now.minusHours(24))
                    >= OneTimeCodes.MAX_FAILED_ATTEMPTS_PER_DAY) {
                continue;
            }
            tokenRepository.lockActive(account.getId(), account.getAccountType(), now,
                    OneTimeCodes.MAX_ATTEMPTS_PER_CODE).ifPresent(candidates::add);
        }

        PasswordResetToken token = candidates.stream()
                .filter(t -> OneTimeCodes.matches(t.getTokenHash(), t.getAccountType(), t.getUserId(), code))
                .findFirst()
                .orElse(null);
        if (token == null) {
            candidates.forEach(t -> tokenRepository.incrementAttempts(t.getId()));
            throw new ResponseStatusException(BAD_REQUEST, INVALID_CODE);
        }

        String encoded = passwordEncoder.encode(newPassword);
        if (RefreshTokenService.ADMIN.equals(token.getAccountType())) {
            userRepository.updatePasswordById(token.getUserId(), encoded);
            userRepository.markEmailVerified(token.getUserId());
        } else {
            clientRepository.updatePasswordById(token.getUserId(), encoded);
            clientRepository.markEmailVerified(token.getUserId());
        }

        // este y cualquier otro codigo pendiente de la cuenta quedan inservibles
        tokenRepository.markAllUsed(token.getUserId(), token.getAccountType(), now);
        // quien tuviera una sesion abierta (p.ej. quien robo la contrasena) la pierde
        refreshTokenService.revokeAll(token.getUserId(), token.getAccountType());
    }

    /** Limpieza diaria de codigos vencidos hace mas de 24 h (3:40 am): el tope diario de fallos los necesita. */
    @Scheduled(cron = "0 40 3 * * *")
    @Transactional
    public void purgeExpired() {
        int deleted = tokenRepository.deleteExpiredBefore(LocalDateTime.now().minusHours(24));
        log.info("Limpieza de codigos de restablecimiento vencidos: {}", deleted);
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
}
