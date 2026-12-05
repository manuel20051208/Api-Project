-- ========================================================
-- V30: chat cliente <-> tienda (admin). Sin broker: Postgres guarda, SSE (/api/chat/stream) entrega.
--   chat_conversations: una por par (cliente, tienda); product_id = producto por el que pregunto (opcional).
--   chat_messages: sender_role dice quien escribio (los ids de clients y users pueden chocar).
-- Ultimo mensaje y no leidos se calculan sobre chat_messages (indices abajo).
-- ========================================================
CREATE TABLE IF NOT EXISTS chat_conversations (
    id              BIGSERIAL PRIMARY KEY,
    client_id       BIGINT    NOT NULL REFERENCES clients (id) ON DELETE CASCADE,
    admin_id        BIGINT    NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    product_id      BIGINT    REFERENCES products (id) ON DELETE SET NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_message_at TIMESTAMP,
    CONSTRAINT uk_chat_conversations_pair UNIQUE (client_id, admin_id)
);

CREATE INDEX IF NOT EXISTS idx_chat_conversations_admin ON chat_conversations (admin_id, last_message_at DESC);
CREATE INDEX IF NOT EXISTS idx_chat_conversations_client ON chat_conversations (client_id, last_message_at DESC);

CREATE TABLE IF NOT EXISTS chat_messages (
    id              BIGSERIAL PRIMARY KEY,
    conversation_id BIGINT        NOT NULL REFERENCES chat_conversations (id) ON DELETE CASCADE,
    sender_role     VARCHAR(10)   NOT NULL,
    body            VARCHAR(2000) NOT NULL,
    created_at      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at         TIMESTAMP,
    CONSTRAINT chk_chat_messages_sender_role CHECK (sender_role IN ('CLIENT', 'ADMIN'))
);

CREATE INDEX IF NOT EXISTS idx_chat_messages_conversation ON chat_messages (conversation_id, id DESC);
CREATE INDEX IF NOT EXISTS idx_chat_messages_unread ON chat_messages (conversation_id, sender_role) WHERE read_at IS NULL;
