package com.apiproject.controllers.auth;

import com.apiproject.DTOs.Auth.ForgotPasswordRequestDTO;
import com.apiproject.DTOs.Auth.VerifyEmailRequestDTO;
import com.apiproject.services.auth.EmailVerificationService;
import com.apiproject.DTOs.Auth.OAuth2ExchangeRequestDTO;
import com.apiproject.services.auth.OAuth2LoginCodeService;
import com.apiproject.DTOs.Auth.RefreshRequestDTO;
import com.apiproject.DTOs.Auth.ResetPasswordRequestDTO;
import com.apiproject.services.auth.PasswordResetService;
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
import org.springframework.http.HttpStatus;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Todo lo de sesion y contrasena que no es login normal: refresh token, logout, olvide mi
 * contrasena, verificacion de correo y canje del codigo de Google. Casi todo es publico porque
 * justamente se usa cuando todavia no hay (o ya no hay) un access token valido.
 */
@Tag(name = "Auth", description = "Renovar sesion (refresh token), cerrar sesion y restablecer contrasena")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class AuthController {

    private final RefreshTokenService refreshTokenService;
    private final AccessTokenDenylistService accessTokenDenylistService;
    private final JwtService jwtService;
    private final PasswordResetService passwordResetService;
    private final OAuth2LoginCodeService oauth2LoginCodeService;
    private final EmailVerificationService emailVerificationService;

    @Operation(summary = "Olvide mi contrasena: manda un codigo de 6 digitos al correo (admin y/o cliente)",
            description = "Publico. Responde 202 con el mismo mensaje exista o no la cuenta (no revela correos "
                    + "registrados). El codigo vence en 30 min, sirve una vez y pedir otro invalida el anterior; "
                    + "maximo 3 solicitudes por cuenta cada 15 min. El correo no lleva token en ningun enlace.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Si el correo esta registrado, se envio el codigo"),
            @ApiResponse(responseCode = "400", description = "Falta el email")
    })
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, String>> forgotPassword(@RequestBody(required = false) ForgotPasswordRequestDTO request) {
        passwordResetService.requestReset(request == null ? null : request.email());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("message",
                "Si el correo esta registrado, te enviamos un codigo para restablecer la contrasena."));
    }

    @Operation(summary = "Restablece la contrasena con email + codigo del correo",
            description = "Publico. Body {email, code, newPassword}; code = 6 digitos (acepta espacios o guion), "
                    + "newPassword de 8 a 72 bytes. Cambia la contrasena, invalida los demas codigos y cierra todas "
                    + "las sesiones de la cuenta; despues hay que iniciar sesion de nuevo. Un codigo muere a los 5 "
                    + "fallos y una cuenta no puede fallar mas de 10 veces en 24 h.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contrasena cambiada"),
            @ApiResponse(responseCode = "400", description = "Codigo invalido, usado, vencido o agotado, o contrasena no valida")
    })
    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(@RequestBody(required = false) ResetPasswordRequestDTO request) {
        passwordResetService.resetPassword(request == null ? null : request.email(),
                request == null ? null : request.code(),
                request == null ? null : request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Verifica el correo con email + codigo del correo",
            description = "Publico. Body {email, code}; code = 6 digitos (acepta espacios o guion). Vence en 24 h, sirve "
                    + "una vez, solo el ultimo enviado y solo si la cuenta sigue teniendo ese correo; 5 fallos por codigo "
                    + "y 10 por cuenta en 24 h. Despues de verificar, el usuario inicia sesion normal (login con "
                    + "contrasena devuelve 403 mientras no verifique).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Correo verificado"),
            @ApiResponse(responseCode = "400", description = "Codigo invalido, usado, vencido o agotado")
    })
    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(@RequestBody(required = false) VerifyEmailRequestDTO request) {
        emailVerificationService.verify(request == null ? null : request.email(),
                request == null ? null : request.code());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Reenvia el codigo de verificacion",
            description = "Publico. Responde 202 con el mismo mensaje exista o no la cuenta (o si ya esta verificada); "
                    + "maximo 3 envios por cuenta cada 15 min. El codigo nuevo invalida el anterior.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Si hay una cuenta sin verificar con ese correo, se envio el codigo"),
            @ApiResponse(responseCode = "400", description = "Falta el email")
    })
    @PostMapping("/resend-verification")
    public ResponseEntity<Map<String, String>> resendVerification(@RequestBody(required = false) ForgotPasswordRequestDTO request) {
        emailVerificationService.resend(request == null ? null : request.email());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("message",
                "Si hay una cuenta sin verificar con ese correo, te enviamos un nuevo codigo."));
    }

    @Operation(summary = "Login con Google: canjea el ?code= de la redireccion por token + refreshToken",
            description = "Publico. El codigo vence a los 60 s y sirve una sola vez. Devuelve lo mismo que /refresh "
                    + "(token, refreshToken, accountType, expiresInMs).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Sesion iniciada"),
            @ApiResponse(responseCode = "401", description = "Codigo invalido, usado o vencido")
    })
    @PostMapping("/oauth2/exchange")
    public RefreshResponseDTO exchangeOAuth2Code(@RequestBody(required = false) OAuth2ExchangeRequestDTO request) {
        return oauth2LoginCodeService.exchange(request == null ? null : request.code());
    }

    @Operation(summary = "Canjea un refresh token por un access token nuevo (el refresh se rota)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "token + refreshToken nuevos"),
            @ApiResponse(responseCode = "401", description = "Refresh invalido, vencido o ya usado (reusarlo cierra todas las sesiones)")
    })
    @PostMapping("/refresh")
    public RefreshResponseDTO refresh(@RequestBody(required = false) RefreshRequestDTO request) {
        return refreshTokenService.refresh(request == null ? null : request.refreshToken());
    }

    @Operation(summary = "Cierra esta sesion: revoca el refresh token del body y, si viene vigente, el access token",
            description = "Publico: funciona aunque el access token ya haya vencido (se autentica con el refreshToken). "
                    + "Siempre 204, tambien si el refresh no existe o ya estaba revocado.")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) RefreshRequestDTO request) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            jwtService.parseTokenMeta(authorization.substring("Bearer ".length()))
                    .ifPresent(meta -> accessTokenDenylistService.revoke(meta.jti(), meta.expiresAt()));
        }
        refreshTokenService.revoke(request == null ? null : request.refreshToken());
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
