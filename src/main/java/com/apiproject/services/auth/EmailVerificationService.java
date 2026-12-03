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

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;

/**
 * Verificacion de email obligatoria para iniciar sesion (admins y clientes), con un codigo de
 * 6 digitos (V24; antes era un enlace con token, que el click-tracking del correo reescribia).
 * <ul>
 *   <li>{@link #sendVerification}: al registrarse o cambiar de correo; crea un codigo (solo el
 *       hash en BD), invalida los anteriores y, tras el commit, lo manda por correo.</li>
 *   <li>{@link #verify}: email + codigo. Una vez, antes de vencer, solo si la cuenta sigue
 *       teniendo ese correo, y con tope de intentos (ver {@link OneTimeCodes}).</li>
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
    static final String INVALID_CODE = "El codigo no es valido o ya vencio. Revisalo o pide uno nuevo.";
    public static final String NOT_VERIFIED = "Debes verificar tu correo antes de iniciar sesion. Revisa tu bandeja o pide un nuevo codigo.";

    private final EmailVerificationTokenRepository tokenRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${app.email-verification.ttl-hours:24}")
    private long ttlHours;

    /** Login de una cuenta con contrasena correcta pero sin verificar = 403 (el front lo distingue del 401). */
    public static void requireVerified(boolean emailVerified) {
        if (!emailVerified) {
            throw new ResponseStatusException(FORBIDDEN, NOT_VERIFIED);
        }
    }

    /** Crea el codigo y programa el correo (sale despues del commit). Devuelve el codigo en claro (tests). */
    @Transactional
    public String sendVerification(Long userId, String accountType, String email, String name) {
        String code = OneTimeCodes.newCode();
        LocalDateTime now = LocalDateTime.now();
        // solo vale el ultimo codigo enviado
        tokenRepository.invalidatePending(userId, accountType, now);
        EmailVerificationToken token = new EmailVerificationToken();
        token.setTokenHash(OneTimeCodes.hash(accountType, userId, code));
        token.setUserId(userId);
        token.setAccountType(accountType);
        token.setEmail(email);
        token.setCreatedAt(now);
        token.setExpiresAt(now.plusHours(ttlHours));
        tokenRepository.save(token);
        eventPublisher.publishEvent(new EmailVerificationRequestedEvent(
                email, name, code, Duration.ofHours(ttlHours)));
        return code;
    }

    /**
     * Codigo mal escrito, equivocado, usado, vencido, agotado o de un correo que la cuenta ya no
     * tiene = 400 con el mismo mensaje. Un fallo suma un intento aunque se responda 400
     * (noRollbackFor): si no, el tope no serviria.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void verify(String email, String rawCode) {
        String code = OneTimeCodes.normalize(rawCode);
        if (!StringUtils.hasText(email) || code == null) {
            throw new ResponseStatusException(BAD_REQUEST, INVALID_CODE);
        }
        LocalDateTime now = LocalDateTime.now();
        List<EmailVerificationToken> candidates = new ArrayList<>();
        for (ResetAccountProjection account : tokenRepository.findUnverifiedAccountsByEmail(email.trim())) {
            if (tokenRepository.sumAttemptsSince(account.getId(), account.getAccountType(), now.minusHours(24))
                    >= OneTimeCodes.MAX_FAILED_ATTEMPTS_PER_DAY) {
                continue;
            }
            tokenRepository.lockActive(account.getId(), account.getAccountType(), now,
                    OneTimeCodes.MAX_ATTEMPTS_PER_CODE).ifPresent(candidates::add);
        }

        for (EmailVerificationToken token : candidates) {
            if (OneTimeCodes.matches(token.getTokenHash(), token.getAccountType(), token.getUserId(), code)) {
                int updated = RefreshTokenService.ADMIN.equals(token.getAccountType())
                        ? tokenRepository.verifyAdmin(token.getUserId(), token.getEmail())
                        : tokenRepository.verifyClient(token.getUserId(), token.getEmail());
                if (updated == 0) {
                    throw new ResponseStatusException(BAD_REQUEST, INVALID_CODE);
                }
                tokenRepository.markAllUsed(token.getUserId(), token.getAccountType(), now);
                return;
            }
        }
        candidates.forEach(t -> tokenRepository.incrementAttempts(t.getId()));
        throw new ResponseStatusException(BAD_REQUEST, INVALID_CODE);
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

    /** Limpieza diaria de codigos vencidos hace mas de 24 h (4:00 am): el tope diario de fallos los necesita. */
    @Scheduled(cron = "0 0 4 * * *")
    @Transactional
    public void purgeExpired() {
        int deleted = tokenRepository.deleteExpiredBefore(LocalDateTime.now().minusHours(24));
        log.info("Limpieza de codigos de verificacion vencidos: {}", deleted);
    }
}
