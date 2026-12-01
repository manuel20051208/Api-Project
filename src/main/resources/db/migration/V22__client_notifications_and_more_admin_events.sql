-- ========================================================
-- V22: notificaciones del cliente + mas eventos del admin
-- ========================================================
-- Admin (tabla notifications de V15), tipos nuevos:
--   RESENA_NUEVA     un cliente reseno un producto de la tienda
--   VENTA_CANCELADA  un cliente cancelo una compra (dentro de las 24 h)
--   CUPON_POR_VENCER un cupon de la tienda vence en 3 dias (aviso diario)
-- Cliente (tabla nueva client_notifications), mismo formato y API que el admin:
--   COMPRA_CONFIRMADA  su compra quedo registrada
--   CUPON_ASIGNADO     una tienda le asigno/envio un cupon
--   VENTA_CANCELADA    la tienda cancelo (total o parcial) una compra suya
-- ========================================================

ALTER TABLE notifications DROP CONSTRAINT IF EXISTS chk_notifications_type;
ALTER TABLE notifications ADD CONSTRAINT chk_notifications_type CHECK (type IN (
    'VENTA_NUEVA', 'STOCK_BAJO', 'CLIENTE_NUEVO', 'RESENA_NUEVA', 'VENTA_CANCELADA', 'CUPON_POR_VENCER'));

CREATE TABLE IF NOT EXISTS client_notifications (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT NOT NULL,
    type VARCHAR(20) NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at TIMESTAMP,
    CONSTRAINT chk_client_notifications_type CHECK (type IN ('COMPRA_CONFIRMADA', 'CUPON_ASIGNADO', 'VENTA_CANCELADA')),
    CONSTRAINT fk_client_notifications_clients FOREIGN KEY (client_id) REFERENCES clients (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_client_notifications_client_id
    ON client_notifications (client_id, id DESC);

CREATE INDEX IF NOT EXISTS idx_client_notifications_client_unread
    ON client_notifications (client_id) WHERE read_at IS NULL;
