package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.McpApiKeyCreatedResponseDTO;
import com.apiproject.DTOs.Admin.McpApiKeyResponseDTO;
import com.apiproject.entities.admin.McpApiKey;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.McpApiKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * API keys del servidor MCP. Cada admin crea las suyas y cada key actua sobre los datos de SU
 * tienda (el filtro pone su user_id en el principal).
 *
 * <p>Formato: {@code bz_} + 32 bytes de {@link SecureRandom} en base64url (sin relleno) = 46
 * caracteres. El prefijo {@code bz_} permite reconocerla si se filtra en un log o en GitHub.</p>
 */
@Service
@RequiredArgsConstructor
public class McpApiKeyService {

    public static final String KEY_PREFIX = "bz_";
    /** Caracteres de la key que se guardan en claro para mostrarla en la lista ("bz_AbC1234"). */
    private static final int DISPLAY_PREFIX_LENGTH = 10;
    /** Tope de keys activas por admin: si llega, que revoque alguna antes de crear otra. */
    static final int MAX_ACTIVE_KEYS = 10;
    /** last_used_at se actualiza como mucho cada 5 minutos por key. */
    private static final long TOUCH_EVERY_MINUTES = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final McpApiKeyRepository repository;

    @Transactional
    public McpApiKeyCreatedResponseDTO create(Long adminId, String name) {
        if (repository.countByUserIdAndRevokedAtIsNull(adminId) >= MAX_ACTIVE_KEYS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Maximo " + MAX_ACTIVE_KEYS + " keys activas: revoca alguna antes de crear otra");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawKey = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        McpApiKey key = new McpApiKey();
        key.setUserId(adminId);
        key.setName(name.trim());
        key.setKeyPrefix(rawKey.substring(0, DISPLAY_PREFIX_LENGTH));
        key.setKeyHash(sha256Hex(rawKey));
        key.setCreatedAt(LocalDateTime.now());
        repository.save(key);

        // La key en claro sale solo en esta respuesta; en la BD queda el hash.
        return new McpApiKeyCreatedResponseDTO(key.getId(), key.getName(), key.getKeyPrefix(), rawKey, key.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public List<McpApiKeyResponseDTO> listActive(Long adminId) {
        return repository.findByUserIdAndRevokedAtIsNullOrderByIdDesc(adminId).stream()
                .map(k -> new McpApiKeyResponseDTO(k.getId(), k.getName(), k.getKeyPrefix(), k.getCreatedAt(), k.getLastUsedAt()))
                .toList();
    }

    /** Revoca (idempotente). 404 si la key no existe o es de otro admin. */
    @Transactional
    public void revoke(Long adminId, Long keyId) {
        McpApiKey key = repository.findByIdAndUserId(keyId, adminId)
                .orElseThrow(() -> new ResourceNotFoundException("API key no encontrada"));
        if (key.getRevokedAt() == null) {
            key.setRevokedAt(LocalDateTime.now());
        }
    }

    /**
     * La usa el filtro de /mcp: devuelve el admin dueño de la key si existe y no esta revocada.
     * Se busca por hash (indice unico), asi la key en claro nunca toca la BD.
     */
    @Transactional
    public Optional<Long> authenticate(String rawKey) {
        if (rawKey == null || !rawKey.startsWith(KEY_PREFIX)) return Optional.empty();
        return repository.findByKeyHashAndRevokedAtIsNull(sha256Hex(rawKey)).map(key -> {
            LocalDateTime now = LocalDateTime.now();
            repository.touchLastUsed(key.getId(), now, now.minusMinutes(TOUCH_EVERY_MINUTES));
            return key.getUserId();
        });
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
