-- ========================================================
-- V29: los servicios profesionales pasan al ADMIN (la cuenta del negocio).
-- * Un CLIENT ya no ofrece servicios: solo busca, contrata, cancela y reseña.
-- * Cada admin elige sus modulos: TIENDA (store_enabled), SERVICIOS (services_enabled) o los dos (minimo uno).
--   Los admins existentes son tiendas: store_enabled = TRUE, services_enabled = FALSE.
-- * professional_profiles queda ligado a users (admin_id) y deja de duplicar foto, telefono, direccion y
--   ubicacion: se leen de users (profile_photo_url, phone, store_address, latitude/longitude).
-- * Un solo catalogo de servicios: services_offered (el de la tienda, con sus cupones) es tambien el de
--   las ofertas del profesional. professional_services desaparece y service_hires apunta a services_offered.
-- * Los perfiles de clientes que existian se borran con sus contrataciones y reseñas (decision del 2026-12-04:
--   no habia profesionales reales). Los datos demo se recrean con scripts/dev/seed_demo.sql.
-- ========================================================

-- 1. Modulos del negocio
ALTER TABLE users ADD COLUMN IF NOT EXISTS store_enabled    BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS services_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users DROP CONSTRAINT IF EXISTS chk_users_business_modules;
ALTER TABLE users ADD CONSTRAINT chk_users_business_modules CHECK (store_enabled OR services_enabled);

-- 2. Perfiles: fuera los de clientes (cascada: contrataciones, reseñas y embeddings)
DELETE FROM professional_profiles;

ALTER TABLE professional_profiles DROP CONSTRAINT IF EXISTS uk_professional_profiles_client;
ALTER TABLE professional_profiles DROP CONSTRAINT IF EXISTS fk_professional_profiles_client;
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS client_id;
ALTER TABLE professional_profiles ADD COLUMN IF NOT EXISTS admin_id BIGINT NOT NULL;
ALTER TABLE professional_profiles ADD CONSTRAINT uk_professional_profiles_admin UNIQUE (admin_id);
ALTER TABLE professional_profiles ADD CONSTRAINT fk_professional_profiles_admin
    FOREIGN KEY (admin_id) REFERENCES users (id) ON DELETE CASCADE;

-- datos que ya tiene la cuenta del admin (el indice de ubicacion de V27 cae con las columnas)
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS photo;
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS phone;
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS address;
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS latitude;
ALTER TABLE professional_profiles DROP COLUMN IF EXISTS longitude;
-- null = se muestra el nombre del negocio (o el nombre del admin)
ALTER TABLE professional_profiles ALTER COLUMN display_name DROP NOT NULL;

-- el buscador filtra por ubicacion del admin
CREATE INDEX IF NOT EXISTS idx_users_location ON users (latitude, longitude) WHERE latitude IS NOT NULL;

-- 3. Un solo catalogo de servicios: services_offered
ALTER TABLE services_offered ALTER COLUMN name_of_service TYPE VARCHAR(80);
ALTER TABLE services_offered ALTER COLUMN description_of_service TYPE VARCHAR(500);
ALTER TABLE services_offered ALTER COLUMN description_of_service DROP NOT NULL;
ALTER TABLE services_offered ADD COLUMN IF NOT EXISTS price_unit VARCHAR(8) NOT NULL DEFAULT 'JOB';
ALTER TABLE services_offered ADD COLUMN IF NOT EXISTS active BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE services_offered ADD COLUMN IF NOT EXISTS created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE services_offered DROP CONSTRAINT IF EXISTS chk_services_offered_unit;
ALTER TABLE services_offered ADD CONSTRAINT chk_services_offered_unit CHECK (price_unit IN ('HOUR', 'JOB', 'VISIT'));
CREATE INDEX IF NOT EXISTS idx_services_offered_user_active ON services_offered (user_id) WHERE active;

ALTER TABLE service_hires DROP CONSTRAINT IF EXISTS fk_service_hires_service;
ALTER TABLE service_hires ADD CONSTRAINT fk_service_hires_service FOREIGN KEY (professional_service_id)
    REFERENCES services_offered (id) ON DELETE SET NULL;
DROP TABLE IF EXISTS professional_services;

-- 4. Notificaciones del profesional: ahora van al admin (tabla notifications)
ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(30);
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS chk_notifications_type;
ALTER TABLE notifications ADD CONSTRAINT chk_notifications_type CHECK (type IN (
    'VENTA_NUEVA', 'STOCK_BAJO', 'CLIENTE_NUEVO', 'RESENA_NUEVA', 'VENTA_CANCELADA', 'CUPON_POR_VENCER',
    'CONTRATACION_NUEVA', 'CONTRATACION_CANCELADA', 'RESENA_RECIBIDA'));
