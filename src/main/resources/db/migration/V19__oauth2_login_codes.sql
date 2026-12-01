-- ========================================================
-- V19: codigo de canje para el login con Google
-- ========================================================
-- Al volver de Google el backend redirige al front con ?code=... (no con el refresh token:
-- una URL queda en el historial, en logs y en el header Referer). El front canjea el codigo
-- en POST /api/auth/oauth2/exchange por access token + refresh token.
-- Solo se guarda el hash SHA-256; vence a los 60 s y sirve una sola vez.
-- Sin FK: account_type dice si user_id es de users (ADMIN) o de clients (CLIENT).
-- ========================================================

CREATE TABLE IF NOT EXISTS oauth2_login_codes (
    id BIGSERIAL PRIMARY KEY,
    code_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    account_type VARCHAR(10) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP,
    CONSTRAINT uk_oauth2_login_codes_hash UNIQUE (code_hash),
    CONSTRAINT chk_oauth2_login_codes_account_type CHECK (account_type IN ('ADMIN', 'CLIENT'))
);

-- limpieza diaria de vencidos
CREATE INDEX IF NOT EXISTS idx_oauth2_login_codes_expires_at
    ON oauth2_login_codes (expires_at);
