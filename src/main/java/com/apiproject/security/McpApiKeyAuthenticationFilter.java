package com.apiproject.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.apiproject.services.admin.McpApiKeyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Optional;

/**
 * Autentica el servidor MCP (/mcp) con una API key en el header {@code X-API-Key}.
 *
 * <p>Dos fuentes de keys:</p>
 * <ol>
 *   <li><b>Keys de cada admin</b> (tabla {@code mcp_api_keys}, se crean en {@code POST /api/user/mcp-keys}):
 *       la peticion actua sobre los datos del admin dueño de la key.</li>
 *   <li><b>Key maestra opcional</b> del .env ({@code MCP_API_KEY} + {@code MCP_ADMIN_ID}), para operar
 *       sin pasar por el front. Vacia = deshabilitada.</li>
 * </ol>
 *
 * <p>Si la key vale, el principal tiene rol {@code MCP} <b>solamente</b>: no es ADMIN, asi que con
 * la key no se puede llamar al resto de la API, solo a /mcp. Key mala o ausente = anonimo = 401.</p>
 *
 * <p>No es un @Component a proposito: Spring Boot registraria cualquier Filter-bean tambien como
 * filtro de servlet (fuera de la cadena de seguridad) y correria dos veces. Lo crea SecurityConfig.</p>
 */
@Slf4j
public class McpApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";
    public static final String ROLE = "MCP";

    private final McpApiKeyService apiKeyService;
    /** SHA-256 de la key maestra del .env; null = sin key maestra. */
    private final byte[] masterKeyHash;
    private final Long masterAdminId;

    public McpApiKeyAuthenticationFilter(McpApiKeyService apiKeyService, String masterKey, Long masterAdminId) {
        this.apiKeyService = apiKeyService;
        boolean hasMaster = masterKey != null && !masterKey.isBlank();
        if (hasMaster && masterAdminId == null) {
            log.warn("MCP: hay MCP_API_KEY pero falta MCP_ADMIN_ID; la key maestra queda deshabilitada");
            hasMaster = false;
        }
        this.masterKeyHash = hasMaster ? sha256(masterKey.trim()) : null;
        this.masterAdminId = masterAdminId;
    }

    /** Solo mira las rutas del servidor MCP; el resto de la API sigue con JWT. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !(path.equals("/mcp") || path.startsWith("/mcp/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String providedKey = request.getHeader(HEADER);

        if (providedKey != null && !providedKey.isBlank()
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            Optional<Long> adminId = resolveAdmin(providedKey.trim());
            if (adminId.isPresent()) {
                AuthenticatedUser principal = new AuthenticatedUser(
                        adminId.get(), "mcp-api-key", ROLE, List.of(new SimpleGrantedAuthority("ROLE_" + ROLE)));
                var authentication = new UsernamePasswordAuthenticationToken(
                        principal, null, principal.getAuthorities());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } else {
                log.warn("MCP: API key invalida o revocada -> method={} uri={} ip={}",
                        request.getMethod(), request.getRequestURI(), request.getRemoteAddr());
            }
        }
        // Sin key o key mala: sigue anonimo y la regla hasRole("MCP") responde 401.
        filterChain.doFilter(request, response);
    }

    /** Primero la key maestra (comparacion en tiempo constante), despues las keys de la tabla. */
    private Optional<Long> resolveAdmin(String key) {
        // MessageDigest.isEqual tarda lo mismo acierte o no: un equals normal corta en el primer
        // byte distinto y por el tiempo de respuesta se podria ir adivinando la key.
        if (masterKeyHash != null && MessageDigest.isEqual(masterKeyHash, sha256(key))) {
            return Optional.of(masterAdminId);
        }
        return apiKeyService.authenticate(key);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
