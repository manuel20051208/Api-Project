package com.apiproject.services.notification;

import com.apiproject.DTOs.Client.EmailPreferencesDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * V31: preferencias de correo por cuenta (tabla email_preferences, clave account_type + account_id).
 * Sin fila = todo prendido. Solo afecta correos de eventos (EventMailListener); los de seguridad
 * (verificar correo, restablecer contrasena) siempre salen.
 */
@Service
@RequiredArgsConstructor
public class EmailPreferencesService {

    /** Tipos de correo que se pueden apagar. CLIENT: los 4. ADMIN: solo HIRES (solicitud nueva). */
    public enum Kind { PURCHASES, COUPONS, CANCELLATIONS, HIRES }

    public static final String CLIENT = "CLIENT";
    public static final String ADMIN = "ADMIN";

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    // Leemos las preferencias; sin fila guardada asumimos que todos los correos estan activos.
    public EmailPreferencesDTO get(String accountType, Long accountId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT purchases, coupons, cancellations, hires FROM email_preferences WHERE account_type=? AND account_id=?",
                accountType, accountId);
        Map<String, Object> row = rows.isEmpty() ? null : rows.get(0);
        boolean hires = row == null || Boolean.TRUE.equals(row.get("hires"));
        if (ADMIN.equals(accountType)) {
            return new EmailPreferencesDTO(null, null, null, hires);
        }
        return new EmailPreferencesDTO(
                row == null || Boolean.TRUE.equals(row.get("purchases")),
                row == null || Boolean.TRUE.equals(row.get("coupons")),
                row == null || Boolean.TRUE.equals(row.get("cancellations")),
                hires);
    }

    /** PUT parcial: null = no cambiar. Para ADMIN se ignoran purchases/coupons/cancellations. */
    @Transactional
    public EmailPreferencesDTO update(String accountType, Long accountId, EmailPreferencesDTO request) {
        EmailPreferencesDTO current = get(accountType, accountId);
        boolean admin = ADMIN.equals(accountType);
        boolean purchases = admin || pick(request.purchases(), current.purchases());
        boolean coupons = admin || pick(request.coupons(), current.coupons());
        boolean cancellations = admin || pick(request.cancellations(), current.cancellations());
        boolean hires = pick(request.hires(), current.hires());
        // El UPSERT deja una fila por cuenta y guarda cambios sin consultar antes si ya existia.
        jdbc.update("""
                INSERT INTO email_preferences (account_type, account_id, purchases, coupons, cancellations, hires, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (account_type, account_id) DO UPDATE SET
                    purchases = EXCLUDED.purchases, coupons = EXCLUDED.coupons,
                    cancellations = EXCLUDED.cancellations, hires = EXCLUDED.hires, updated_at = CURRENT_TIMESTAMP
                """, accountType, accountId, purchases, coupons, cancellations, hires);
        return get(accountType, accountId);
    }

    /** Lo usa EventMailListener antes de mandar: true si la cuenta quiere ese tipo de correo. */
    @Transactional(readOnly = true)
    public boolean wants(String accountType, Long accountId, Kind kind) {
        String column = switch (kind) {
            case PURCHASES -> "purchases";
            case COUPONS -> "coupons";
            case CANCELLATIONS -> "cancellations";
            case HIRES -> "hires";
        };
        List<Boolean> rows = jdbc.queryForList(
                "SELECT " + column + " FROM email_preferences WHERE account_type=? AND account_id=?",
                Boolean.class, accountType, accountId);
        return rows.isEmpty() || Boolean.TRUE.equals(rows.get(0));
    }

    private static boolean pick(Boolean requested, Boolean current) {
        return requested != null ? requested : !Boolean.FALSE.equals(current);
    }
}
