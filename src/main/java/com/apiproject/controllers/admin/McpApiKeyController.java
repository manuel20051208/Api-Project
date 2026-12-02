package com.apiproject.controllers.admin;

import com.apiproject.DTOs.Admin.McpApiKeyCreateRequestDTO;
import com.apiproject.DTOs.Admin.McpApiKeyCreatedResponseDTO;
import com.apiproject.DTOs.Admin.McpApiKeyResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.admin.McpApiKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Gestion de las API keys del servidor MCP. Bajo /api/user/** = solo ADMIN (con su JWT). */
@Tag(name = "MCP API keys", description = "Keys para conectar IAs (Claude, etc.) al servidor MCP /mcp")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/user/mcp-keys")
public class McpApiKeyController {

    private final McpApiKeyService mcpApiKeyService;

    @Operation(summary = "Crea una key. La respuesta trae la key completa UNA sola vez (409 si ya hay 10 activas)")
    @PostMapping
    public ResponseEntity<McpApiKeyCreatedResponseDTO> create(@AuthenticationPrincipal AuthenticatedUser admin,
                                                              @Valid @RequestBody McpApiKeyCreateRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mcpApiKeyService.create(admin.id(), request.name()));
    }

    @Operation(summary = "Keys activas del admin (sin la key: solo nombre, prefijo, creada y ultimo uso)")
    @GetMapping
    public List<McpApiKeyResponseDTO> list(@AuthenticationPrincipal AuthenticatedUser admin) {
        return mcpApiKeyService.listActive(admin.id());
    }

    @Operation(summary = "Revoca una key (204, idempotente; 404 si no es tuya). Deja de funcionar al instante")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal AuthenticatedUser admin, @PathVariable Long id) {
        mcpApiKeyService.revoke(admin.id(), id);
        return ResponseEntity.noContent().build();
    }
}
