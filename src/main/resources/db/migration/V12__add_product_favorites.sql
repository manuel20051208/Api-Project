-- ========================================================
-- V12: Favoritos de productos (antes vivian en localStorage del front)
-- Un favorito por cliente y producto.
-- ========================================================

CREATE TABLE IF NOT EXISTS product_favorites (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_product_favorites_client_product UNIQUE (client_id, product_id),
    CONSTRAINT fk_product_favorites_clients
        FOREIGN KEY (client_id) REFERENCES clients (id) ON DELETE CASCADE,
    CONSTRAINT fk_product_favorites_products
        FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE
);

-- "Mis favoritos" ordenado por fecha (el UNIQUE ya cubre la busqueda por cliente+producto)
CREATE INDEX IF NOT EXISTS idx_product_favorites_client_date
    ON product_favorites (client_id, created_at DESC, id DESC);
