-- ========================================================
-- V21: codigo de cupon unico (sin distinguir mayusculas)
-- ========================================================
-- La compra busca el cupon solo por codigo (normal y SH), asi que un codigo repetido
-- rompe el canje. Desde 2026-11-30 la app ya responde 409 al crear/editar un duplicado;
-- este indice cierra la carrera de dos altas simultaneas (DataIntegrityViolation -> 409).
-- Servicios no aplica: sus cupones se buscan por tienda.
--
-- Si una BD ya tiene duplicados viejos el indice NO se crea (para no tumbar el deploy):
-- queda un WARNING en el log de Flyway. Limpiar los duplicados y crear el indice a mano:
--   SELECT LOWER(cupon_code), COUNT(*) FROM cupons GROUP BY 1 HAVING COUNT(*) > 1;
--   SELECT LOWER(sh_cupon_code), COUNT(*) FROM secondhand_cupons GROUP BY 1 HAVING COUNT(*) > 1;
-- ========================================================

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM cupons GROUP BY LOWER(cupon_code) HAVING COUNT(*) > 1) THEN
        RAISE WARNING 'V21: hay codigos de cupon duplicados en cupons; no se creo uk_cupons_code_lower';
    ELSE
        CREATE UNIQUE INDEX IF NOT EXISTS uk_cupons_code_lower ON cupons (LOWER(cupon_code));
        -- el btree no unico de V1 queda sobrando
        DROP INDEX IF EXISTS idx_cupons_code;
    END IF;

    IF EXISTS (SELECT 1 FROM secondhand_cupons GROUP BY LOWER(sh_cupon_code) HAVING COUNT(*) > 1) THEN
        RAISE WARNING 'V21: hay codigos de cupon duplicados en secondhand_cupons; no se creo uk_secondhand_cupons_code_lower';
    ELSE
        CREATE UNIQUE INDEX IF NOT EXISTS uk_secondhand_cupons_code_lower ON secondhand_cupons (LOWER(sh_cupon_code));
        DROP INDEX IF EXISTS idx_secondhand_cupons_code;
    END IF;
END $$;
