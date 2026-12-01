-- ========================================================
-- V17: geolocalizacion de tiendas (vendedores cercanos)
-- ========================================================
-- Una tienda = un admin (tabla users). Coordenadas WGS84 en grados con 6 decimales
-- (~0,11 m de precision). Las dos van juntas: o ambas o ninguna.
-- Sin PostGIS (la imagen postgres:16-alpine no lo trae): la distancia se calcula con
-- Haversine en SQL, con un prefiltro por "caja" lat/lng que si usa el indice.
-- ========================================================

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS latitude      NUMERIC(9, 6),
    ADD COLUMN IF NOT EXISTS longitude     NUMERIC(9, 6),
    ADD COLUMN IF NOT EXISTS store_address VARCHAR(255);

ALTER TABLE users DROP CONSTRAINT IF EXISTS chk_users_latitude;
ALTER TABLE users ADD CONSTRAINT chk_users_latitude
    CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90);

ALTER TABLE users DROP CONSTRAINT IF EXISTS chk_users_longitude;
ALTER TABLE users ADD CONSTRAINT chk_users_longitude
    CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180);

ALTER TABLE users DROP CONSTRAINT IF EXISTS chk_users_coordinates_pair;
ALTER TABLE users ADD CONSTRAINT chk_users_coordinates_pair
    CHECK ((latitude IS NULL) = (longitude IS NULL));

-- Solo las tiendas con ubicacion entran al indice (la mayoria de filas no la tendran al inicio).
CREATE INDEX IF NOT EXISTS idx_users_location
    ON users (latitude, longitude)
    WHERE latitude IS NOT NULL;
