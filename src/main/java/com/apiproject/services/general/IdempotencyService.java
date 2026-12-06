package com.apiproject.services.general;

import com.apiproject.entities.general.IdempotencyKey;
import com.apiproject.exceptions.IdempotencyKeyReusedException;
import com.apiproject.exceptions.InvalidIdempotencyKeyException;
import com.apiproject.repositories.general.IdempotencyKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Pagos idempotentes: la misma llave (por cliente y tipo de compra) siempre devuelve la misma
 * respuesta. Se usa dentro de la transaccion de la compra, asi la llave y la venta se guardan
 * juntas o no se guarda ninguna.
 */
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Pattern KEY_FORMAT = Pattern.compile("^[A-Za-z0-9_:.-]{8,100}$");

    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final JsonMapper jsonMapper;

    @Value("${app.idempotency.ttl-hours:24}")
    private long ttlHours;

    /**
     * Reclama la llave para esta compra. Vacio = la llave es nueva y hay que ejecutar la compra;
     * con valor = la compra ya se hizo y se devuelve la respuesta guardada (no se cobra de nuevo).
     */
    @Transactional
    public <T> Optional<T> claimOrReplay(Long clientId, String scope, String key, Object request, Class<T> responseType) {
        validateKey(key);
        String requestHash = hash(request);

        if (idempotencyKeyRepository.tryClaim(clientId, scope, key, requestHash, LocalDateTime.now()) == 1) {
            return Optional.empty();
        }

        IdempotencyKey existing = idempotencyKeyRepository.findByClientIdAndScopeAndIdemKey(clientId, scope, key)
                .orElseThrow(() -> new IllegalStateException("Idempotency key vanished: " + key));
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }
        return Optional.of(jsonMapper.readValue(existing.getResponseBody(), responseType));
    }

    /** Guarda la respuesta de la compra junto a su llave (misma transaccion). */
    @Transactional
    public void storeResponse(Long clientId, String scope, String key, Object response) {
        idempotencyKeyRepository.saveResponse(clientId, scope, key, jsonMapper.writeValueAsString(response));
    }

    // Limpieza cada hora: pasado el TTL un reintento ya no tiene sentido y la tabla no crece sin limite.
    @Scheduled(cron = "0 15 * * * *")
    @Transactional
    public void purgeExpired() {
        idempotencyKeyRepository.deleteOlderThan(LocalDateTime.now().minusHours(ttlHours));
    }

    private void validateKey(String key) {
        if (key == null || !KEY_FORMAT.matcher(key).matches()) {
            throw new InvalidIdempotencyKeyException(
                    "Idempotency-Key invalido: usa de 8 a 100 caracteres (letras, numeros, - _ : .), p. ej. un UUID");
        }
    }

    private String hash(Object request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(jsonMapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
