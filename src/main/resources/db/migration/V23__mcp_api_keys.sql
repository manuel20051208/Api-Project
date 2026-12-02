-- ========================================================
-- V23: API keys del servidor MCP (/mcp)
-- ========================================================
-- Cada admin genera sus keys desde el front (POST /api/user/mcp-keys). Se guarda SOLO el
-- SHA-256 de la key (como los tokens de reset/verificacion): si se filtra la BD, las keys no
-- sirven. La key completa se muestra una sola vez al crearla. key_prefix = primeros caracteres,
-- solo para que el admin la reconozca en la lista. revoked_at != NULL = revocada.
-- ========================================================

CREATE TABLE IF NOT EXISTS mcp_api_keys (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    key_prefix VARCHAR(16) NOT NULL,
    key_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at TIMESTAMP,
    revoked_at TIMESTAMP,
    CONSTRAINT uq_mcp_api_keys_hash UNIQUE (key_hash),
    CONSTRAINT fk_mcp_api_keys_users FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_mcp_api_keys_user ON mcp_api_keys (user_id, id DESC);
