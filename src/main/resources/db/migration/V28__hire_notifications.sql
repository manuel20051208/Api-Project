-- ========================================================
-- V28: notificaciones de contrataciones de profesionales (V27) en client_notifications.
-- El profesional y quien lo contrata son clientes, asi que todo va a la tabla del cliente:
--   CONTRATACION_NUEVA      -> al profesional: le llego una solicitud
--   CONTRATACION_ACEPTADA   -> al cliente: el profesional acepto
--   CONTRATACION_RECHAZADA  -> al cliente: el profesional rechazo
--   CONTRATACION_COMPLETADA -> al cliente: trabajo terminado (invita a resenar)
--   CONTRATACION_CANCELADA  -> a la otra parte de quien cancelo
--   RESENA_RECIBIDA         -> al profesional: le dejaron una resena verificada
-- ========================================================
-- type era VARCHAR(20) y CONTRATACION_COMPLETADA tiene 23 letras.
ALTER TABLE client_notifications ALTER COLUMN type TYPE VARCHAR(30);
ALTER TABLE client_notifications DROP CONSTRAINT IF EXISTS chk_client_notifications_type;
ALTER TABLE client_notifications ADD CONSTRAINT chk_client_notifications_type CHECK (type IN (
    'COMPRA_CONFIRMADA', 'CUPON_ASIGNADO', 'VENTA_CANCELADA',
    'CONTRATACION_NUEVA', 'CONTRATACION_ACEPTADA', 'CONTRATACION_RECHAZADA',
    'CONTRATACION_COMPLETADA', 'CONTRATACION_CANCELADA', 'RESENA_RECIBIDA'));
