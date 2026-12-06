-- Pagos idempotentes: una llave por cliente + tipo de compra. La respuesta se guarda en la misma
-- transaccion de la compra, asi un reintento con la misma llave devuelve la misma compra.
CREATE TABLE IF NOT EXISTS idempotency_keys (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT NOT NULL,
    scope VARCHAR(40) NOT NULL,
    idem_key VARCHAR(100) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    response_body TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_idempotency_keys_client_scope_key UNIQUE (client_id, scope, idem_key),
    CONSTRAINT fk_idempotency_keys_clients
        FOREIGN KEY (client_id)
        REFERENCES clients (id)
        ON DELETE CASCADE
);

-- La limpieza horaria borra por antiguedad.
CREATE INDEX IF NOT EXISTS idx_idempotency_keys_created_at ON idempotency_keys (created_at);
