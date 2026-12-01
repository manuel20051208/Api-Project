-- ========================================================
-- V18: "olvide mi contrasena"
-- ========================================================
-- Un token por solicitud. Solo se guarda el hash SHA-256 (el valor real viaja solo en el
-- correo). Vence a los 30 min (configurable) y se usa una sola vez: al usarlo se marcan
-- tambien los demas tokens pendientes de la misma cuenta.
-- Sin FK: account_type dice si user_id es de users (ADMIN) o de clients (CLIENT).
-- ========================================================

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id BIGSERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    account_type VARCHAR(10) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP,
    CONSTRAINT uk_password_reset_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_password_reset_tokens_account_type CHECK (account_type IN ('ADMIN', 'CLIENT'))
);

-- limite de solicitudes por cuenta (ultimos 15 min) y "usar uno invalida los demas"
CREATE INDEX IF NOT EXISTS idx_password_reset_tokens_account
    ON password_reset_tokens (account_type, user_id, created_at);

-- limpieza diaria de vencidos
CREATE INDEX IF NOT EXISTS idx_password_reset_tokens_expires_at
    ON password_reset_tokens (expires_at);
