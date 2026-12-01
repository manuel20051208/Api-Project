package com.apiproject.controllers.auth;

import com.apiproject.DTOs.Auth.RefreshRequestDTO;
import com.apiproject.DTOs.Auth.RefreshResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.security.JwtService;
import com.apiproject.services.auth.AccessTokenDenylistService;
import com.apiproject.services.auth.RefreshTokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Auth", description = "Renovar sesion (refresh token) y cerrar sesion")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class AuthController {

    private final RefreshTokenService refreshTokenService;
    private final AccessTokenDenylistService accessTokenDenylistService;
    private final JwtService jwtService;

    @Operation(summary = "Canjea un refresh token por un access token nuevo (el refresh se rota)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "token + refreshToken nuevos"),
            @ApiResponse(responseCode = "401", description = "Refresh invalido, vencido o ya usado (reusarlo cierra todas las sesiones)")
    })
    @PostMapping("/refresh")
    public RefreshResponseDTO refresh(@RequestBody(required = false) RefreshRequestDTO request) {
        return refreshTokenService.refresh(request == null ? null : request.refreshToken());
    }

    @Operation(summary = "Cierra esta sesion: invalida el access token actual y, si viene, el refresh token")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            @RequestBody(required = false) RefreshRequestDTO request) {
        jwtService.parseTokenMeta(authorization.substring("Bearer ".length()))
                .ifPresent(meta -> accessTokenDenylistService.revoke(meta.jti(), meta.expiresAt()));
        refreshTokenService.revoke(request == null ? null : request.refreshToken(), user.id(), user.accountType());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Cierra todas las sesiones del usuario (refresh tokens) e invalida el access token actual")
    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        jwtService.parseTokenMeta(authorization.substring("Bearer ".length()))
                .ifPresent(meta -> accessTokenDenylistService.revoke(meta.jti(), meta.expiresAt()));
        refreshTokenService.revokeAll(user.id(), user.accountType());
        return ResponseEntity.noContent().build();
    }
}
