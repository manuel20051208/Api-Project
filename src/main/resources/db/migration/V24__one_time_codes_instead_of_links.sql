-- ========================================================
-- V24: codigo de 6 digitos en vez de enlace con token (verificar correo y restablecer contrasena)
-- ========================================================
-- El click-tracking del proveedor de correo (Brevo) reescribia los enlaces y el token pasaba
-- por su redirector. Ahora el correo lleva un codigo que el usuario escribe en el front.
-- * token_hash guarda SHA-256(account_type:user_id:codigo): ya no es unico (dos cuentas pueden
--   recibir el mismo codigo) y se busca por cuenta, no por hash.
-- * attempts: intentos fallidos. Un codigo muere a los 5 fallos y una cuenta no puede fallar
--   mas de 10 veces en 24 h (con 6 digitos, eso es lo que impide adivinarlo).
-- * Los enlaces pendientes de antes de este deploy quedan inservibles (se pide un codigo nuevo).
-- ========================================================

ALTER TABLE password_reset_tokens DROP CONSTRAINT IF EXISTS uk_password_reset_tokens_hash;
ALTER TABLE password_reset_tokens ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0;
UPDATE password_reset_tokens SET used_at = CURRENT_TIMESTAMP WHERE used_at IS NULL;

ALTER TABLE email_verification_tokens DROP CONSTRAINT IF EXISTS uk_email_verification_tokens_hash;
ALTER TABLE email_verification_tokens ADD COLUMN IF NOT EXISTS attempts INT NOT NULL DEFAULT 0;
UPDATE email_verification_tokens SET used_at = CURRENT_TIMESTAMP WHERE used_at IS NULL;
