package com.apiproject.services.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Codigos de 6 digitos que viajan por correo (verificar correo, restablecer contrasena).
 * Reemplazan a los enlaces con token: el click-tracking del proveedor de correo no puede
 * reescribir algo que el usuario escribe a mano.
 * <p>
 * Con solo 10^6 valores, lo que los protege es el limite de intentos (ver {@link #MAX_ATTEMPTS_PER_CODE}
 * y {@link #MAX_FAILED_ATTEMPTS_PER_DAY}), no el hash. En BD se guarda SHA-256 de
 * {@code accountType:userId:codigo} para que el codigo no quede en claro.
 */
public final class OneTimeCodes {

    public static final int LENGTH = 6;
    /** Fallos que aguanta un codigo antes de morir. */
    public static final int MAX_ATTEMPTS_PER_CODE = 5;
    /** Fallos que aguanta una cuenta en 24 h sumando todos sus codigos. */
    public static final int MAX_FAILED_ATTEMPTS_PER_DAY = 10;

    private static final SecureRandom RANDOM = new SecureRandom();

    private OneTimeCodes() {
    }

    // Generamos seis digitos, incluidos los ceros iniciales, para que se puedan copiar del correo.
    public static String newCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    /** Quita espacios y guiones ("123 456", "123-456"). null si no quedan exactamente 6 digitos. */
    public static String normalize(String input) {
        if (input == null) {
            return null;
        }
        String digits = input.replaceAll("[\\s-]", "");
        return digits.matches("\\d{" + LENGTH + "}") ? digits : null;
    }

    // Atamos el hash a la cuenta para que un mismo codigo no sirva en otra.
    public static String hash(String accountType, Long userId, String code) {
        return OpaqueTokens.sha256(accountType + ":" + userId + ":" + code);
    }

    /** Comparacion en tiempo constante. */
    public static boolean matches(String storedHash, String accountType, Long userId, String code) {
        return storedHash != null && MessageDigest.isEqual(
                storedHash.getBytes(StandardCharsets.US_ASCII),
                hash(accountType, userId, code).getBytes(StandardCharsets.US_ASCII));
    }
}
