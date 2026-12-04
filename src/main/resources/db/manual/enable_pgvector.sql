-- Ejecutar manualmente si V25 corrio cuando el servidor aun no tenia pgvector instalado.
-- Esta carpeta no la lee Flyway; instalar pgvector en PostgreSQL antes de ejecutar este archivo.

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

-- Vecinos mas cercanos por coseno; igual que el bloque pgvector de V25.
CREATE INDEX IF NOT EXISTS idx_product_embeddings_hnsw
    ON product_embeddings USING hnsw (embedding vector_cosine_ops);

-- V27: lo mismo para los perfiles de profesionales (requiere que V27 ya haya creado professional_profiles).
CREATE TABLE IF NOT EXISTS professional_embeddings (
    profile_id   BIGINT       PRIMARY KEY,
    embedding    vector(768)  NOT NULL,
    content_hash VARCHAR(64)  NOT NULL,
    model        VARCHAR(100) NOT NULL,
    updated_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_professional_embeddings_profile FOREIGN KEY (profile_id)
        REFERENCES professional_profiles (id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_professional_embeddings_hnsw
    ON professional_embeddings USING hnsw (embedding vector_cosine_ops);
