-- ========================================================
-- V20: verificacion de email obligatoria para iniciar sesion
-- ========================================================
-- Las cuentas que ya existen quedan verificadas (si no, nadie podria entrar despues del
-- deploy); las nuevas nacen sin verificar y no pueden iniciar sesion hasta abrir el enlace.
-- Google ya verifico el correo: esas cuentas se marcan al entrar con Google.
-- ========================================================

ALTER TABLE users   ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE clients ADD COLUMN IF NOT EXISTS email_verified BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users   ALTER COLUMN email_verified SET DEFAULT FALSE;
ALTER TABLE clients ALTER COLUMN email_verified SET DEFAULT FALSE;

-- Un token por envio. Solo el hash SHA-256. email = correo al que se mando: si la cuenta
-- cambia de correo despues, el enlace viejo ya no verifica el nuevo.
-- Sin FK: account_type dice si user_id es de users (ADMIN) o de clients (CLIENT).
CREATE TABLE IF NOT EXISTS email_verification_tokens (
    id BIGSERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    account_type VARCHAR(10) NOT NULL,
    email VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP,
    CONSTRAINT uk_email_verification_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_email_verification_tokens_account_type CHECK (account_type IN ('ADMIN', 'CLIENT'))
);

-- limite de reenvios por cuenta y "verificar invalida los demas"
CREATE INDEX IF NOT EXISTS idx_email_verification_tokens_account
    ON email_verification_tokens (account_type, user_id, created_at);

-- limpieza diaria de vencidos
CREATE INDEX IF NOT EXISTS idx_email_verification_tokens_expires_at
    ON email_verification_tokens (expires_at);
