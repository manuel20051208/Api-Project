-- V31 (2026-12-05)
-- 1) Cupones de servicio en contrataciones: el cliente manda cuponCode al contratar; se canjea al crear
--    (reserva el uso) y se devuelve si la contratacion se rechaza o se cancela. El descuento (%) queda
--    guardado en la contratacion y se aplica al agreed_price cuando el profesional lo fija.
ALTER TABLE service_hires
    ADD COLUMN IF NOT EXISTS service_cupon_id BIGINT,
    ADD COLUMN IF NOT EXISTS discount_percent NUMERIC(5, 2);
ALTER TABLE service_hires DROP CONSTRAINT IF EXISTS fk_service_hires_cupon;
ALTER TABLE service_hires ADD CONSTRAINT fk_service_hires_cupon FOREIGN KEY (service_cupon_id)
    REFERENCES services_cupon (id) ON DELETE SET NULL;
ALTER TABLE service_hires DROP CONSTRAINT IF EXISTS chk_service_hires_discount;
ALTER TABLE service_hires ADD CONSTRAINT chk_service_hires_discount
    CHECK (discount_percent IS NULL OR (discount_percent > 0 AND discount_percent <= 100));

-- Registro de uso ligado a la contratacion que lo consumio (para poder devolverlo).
ALTER TABLE services_cupons_used_by_clients ADD COLUMN IF NOT EXISTS hire_id BIGINT;
ALTER TABLE services_cupons_used_by_clients DROP CONSTRAINT IF EXISTS fk_services_cupons_used_hire;
ALTER TABLE services_cupons_used_by_clients ADD CONSTRAINT fk_services_cupons_used_hire FOREIGN KEY (hire_id)
    REFERENCES service_hires (id) ON DELETE SET NULL;
CREATE INDEX IF NOT EXISTS idx_services_cupons_used_hire ON services_cupons_used_by_clients (hire_id);

-- 2) Preferencias de correo. Sin fila = todo prendido. Los correos de seguridad (verificar correo,
--    restablecer contrasena) no se pueden apagar y no pasan por aqui.
CREATE TABLE IF NOT EXISTS email_preferences (
    account_type  VARCHAR(6) NOT NULL,
    account_id    BIGINT     NOT NULL,
    purchases     BOOLEAN    NOT NULL DEFAULT TRUE,  -- CLIENT: compra confirmada
    coupons       BOOLEAN    NOT NULL DEFAULT TRUE,  -- CLIENT: cupon recibido
    cancellations BOOLEAN    NOT NULL DEFAULT TRUE,  -- CLIENT: compra cancelada por la tienda
    hires         BOOLEAN    NOT NULL DEFAULT TRUE,  -- CLIENT: solicitud aceptada / ADMIN: solicitud nueva
    updated_at    TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (account_type, account_id),
    CONSTRAINT chk_email_preferences_type CHECK (account_type IN ('CLIENT', 'ADMIN'))
);
