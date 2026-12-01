-- ========================================================
-- V15: notificaciones del admin (antes solo localStorage en el front)
-- Se escriben DESPUES del commit de la compra (listener AFTER_COMMIT) y se empujan
-- por SSE a GET /api/notification/stream. type: VENTA_NUEVA | STOCK_BAJO | CLIENTE_NUEVO.
-- ========================================================

CREATE TABLE IF NOT EXISTS notifications (
    id BIGSERIAL PRIMARY KEY,
    admin_id BIGINT NOT NULL,
    type VARCHAR(20) NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at TIMESTAMP,
    CONSTRAINT chk_notifications_type CHECK (type IN ('VENTA_NUEVA', 'STOCK_BAJO', 'CLIENTE_NUEVO')),
    CONSTRAINT fk_notifications_users FOREIGN KEY (admin_id) REFERENCES users (id) ON DELETE CASCADE
);

-- listado (mas nuevas primero) y "desde el id X" tras reconectar
CREATE INDEX IF NOT EXISTS idx_notifications_admin_id
    ON notifications (admin_id, id DESC);

-- contador de no leidas
CREATE INDEX IF NOT EXISTS idx_notifications_admin_unread
    ON notifications (admin_id) WHERE read_at IS NULL;
