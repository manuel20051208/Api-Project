-- ========================================================
-- V25: busqueda semantica de productos (pgvector) + busqueda de texto difusa
-- ========================================================
-- 1. Indices trigram en productos nuevos (los SH ya tienen el de nombre desde V10): la busqueda
--    de texto (y el respaldo cuando no hay embeddings) usa ILIKE / similarity().
-- 2. product_embeddings: un vector por producto (nuevo o de segunda mano). Solo si el servidor
--    tiene la extension pgvector instalada (imagen pgvector o paquete del SO). Si no la tiene,
--    la migracion NO falla: deja un WARNING y la API funciona solo con busqueda de texto.
--    Para activarla despues de instalar pgvector: correr db/manual/enable_pgvector.sql (mismo DDL).
-- * Dimension fija 768 (OpenAI text-embedding-3-* con dimensions=768, Gemini text-embedding-004,
--   nomic-embed-text): el indice HNSW exige dimension fija. Cambiar de dimension = nueva migracion.
-- * content_hash = SHA-256 del texto embebido + modelo: solo se recalcula si cambio el producto
--   o el modelo. model queda guardado para saber que filas re-embeber al cambiar de proveedor.
-- * Sin FK: product_type dice si product_id es de products (NEW) o secondhand_product (SECOND_HAND).
-- ========================================================

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_products_lower_name_trgm
    ON products USING GIN (LOWER(name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_products_lower_description_trgm
    ON products USING GIN (LOWER(description) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_secondhand_product_lower_description_trgm
    ON secondhand_product USING GIN (LOWER(description) gin_trgm_ops);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'vector') THEN
        CREATE EXTENSION IF NOT EXISTS vector;

        CREATE TABLE IF NOT EXISTS product_embeddings (
            product_type VARCHAR(12) NOT NULL,
            product_id   BIGINT      NOT NULL,
            embedding    vector(768) NOT NULL,
            content_hash VARCHAR(64) NOT NULL,
            model        VARCHAR(100) NOT NULL,
            updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
            CONSTRAINT pk_product_embeddings PRIMARY KEY (product_type, product_id),
            CONSTRAINT chk_product_embeddings_type CHECK (product_type IN ('NEW', 'SECOND_HAND'))
        );

        -- vecinos mas cercanos por coseno (operador <=>). HNSW: buen recall sin entrenar (a diferencia
        -- de IVFFlat) y sirve con la tabla vacia. Parametros por defecto (m=16, ef_construction=64).
        CREATE INDEX IF NOT EXISTS idx_product_embeddings_hnsw
            ON product_embeddings USING hnsw (embedding vector_cosine_ops);
    ELSE
        RAISE WARNING 'pgvector no esta instalado: product_embeddings no se creo y la busqueda queda solo por texto. Instala pgvector y corre db/manual/enable_pgvector.sql';
    END IF;
END $$;
