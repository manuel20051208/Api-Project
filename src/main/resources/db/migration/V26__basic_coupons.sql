-- ========================================================
-- V26: cupones basicos (codigo + inicio + fin + %) para los tres tipos
-- ========================================================
-- start_date: desde cuando vale el cupon. NULL = vale desde que se creo (los cupones viejos).
-- applies_to_all: el cupon aplica a TODOS los productos/servicios de la tienda, tambien a los
--   que se creen despues; no usa los enlaces por producto (product_cupons_applied, etc.).
--   Lo crea POST /basic; el avanzado (productos elegidos uno por uno) queda en FALSE.

ALTER TABLE cupons
    ADD COLUMN IF NOT EXISTS start_date     TIMESTAMP,
    ADD COLUMN IF NOT EXISTS applies_to_all BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE secondhand_cupons
    ADD COLUMN IF NOT EXISTS start_date     TIMESTAMP,
    ADD COLUMN IF NOT EXISTS applies_to_all BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE services_cupon
    ADD COLUMN IF NOT EXISTS start_date     TIMESTAMP,
    ADD COLUMN IF NOT EXISTS applies_to_all BOOLEAN NOT NULL DEFAULT FALSE;
