-- ========================================================
-- V14: refresh tokens (rotacion) + revocacion de access tokens (logout)
-- ========================================================
-- refresh_tokens: se guarda SOLO el hash SHA-256 del token (si se filtra la tabla
-- no sirve para entrar). Cada uso lo revoca y emite otro (rotacion); reusar uno
-- revocado = posible robo -> se revocan todas las sesiones de ese usuario.
-- revoked_access_tokens: lista negra por jti hasta que el JWT expire solo.
-- Ambas se limpian con un job diario (filas vencidas).
-- ========================================================

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id BIGSERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    account_type VARCHAR(10) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    revoked_at TIMESTAMP,
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_refresh_tokens_account_type CHECK (account_type IN ('ADMIN', 'CLIENT'))
);

-- revocar todas las sesiones activas de un usuario (logout-all, reuso, cambio de contrasena)
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user_active
    ON refresh_tokens (account_type, user_id) WHERE revoked_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_expires_at
    ON refresh_tokens (expires_at);

CREATE TABLE IF NOT EXISTS revoked_access_tokens (
    jti VARCHAR(36) PRIMARY KEY,
    expires_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_revoked_access_tokens_expires_at
    ON revoked_access_tokens (expires_at);
