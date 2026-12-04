-- ========================================================
-- V27: profesionales independientes (personas que ofrecen sus servicios) + contrataciones
--      + reseñas verificadas + busqueda semantica de profesionales (pgvector)
-- ========================================================
-- * Un profesional es un CLIENTE que activa su perfil (una persona, no una tienda): la misma cuenta
--   contrata a otros y puede ser contratada. Las tiendas (users) NO tienen perfil profesional; los
--   services_offered de las tiendas siguen igual y no entran en este modulo.
-- * Contratacion (service_hires): PENDING -> ACCEPTED | REJECTED; ACCEPTED -> COMPLETED;
--   PENDING/ACCEPTED -> CANCELLED (cualquiera de los dos). Solo una contratacion COMPLETED admite
--   UNA resena del cliente que contrato (resena verificada): de ahi salen las estadisticas de confianza.
-- * professional_embeddings: un vector por perfil, SOLO si el servidor tiene pgvector (igual que V25).
-- ========================================================

CREATE TABLE IF NOT EXISTS professional_profiles (
    id                BIGSERIAL PRIMARY KEY,
    client_id         BIGINT        NOT NULL,
    display_name      VARCHAR(80)   NOT NULL,
    headline          VARCHAR(120)  NOT NULL,
    bio               VARCHAR(1000),
    category          VARCHAR(40)   NOT NULL,
    skills            VARCHAR(500),
    years_experience  SMALLINT,
    hourly_rate       NUMERIC(12, 2),
    photo             VARCHAR(500),
    phone             VARCHAR(20),
    address           VARCHAR(255),
    latitude          NUMERIC(9, 6) NOT NULL,
    longitude         NUMERIC(9, 6) NOT NULL,
    service_radius_km NUMERIC(5, 1) NOT NULL DEFAULT 10,
    available         BOOLEAN       NOT NULL DEFAULT TRUE,
    active            BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_professional_profiles_client UNIQUE (client_id),
    CONSTRAINT fk_professional_profiles_client FOREIGN KEY (client_id) REFERENCES clients (id) ON DELETE CASCADE,
    CONSTRAINT chk_professional_profiles_lat CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_professional_profiles_lng CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_professional_profiles_radius CHECK (service_radius_km > 0 AND service_radius_km <= 100),
    CONSTRAINT chk_professional_profiles_years CHECK (years_experience IS NULL OR years_experience BETWEEN 0 AND 80),
    CONSTRAINT chk_professional_profiles_rate CHECK (hourly_rate IS NULL OR hourly_rate >= 0)
);

-- prefiltro por caja geografica (igual que idx_users_location de V17)
CREATE INDEX IF NOT EXISTS idx_professional_profiles_location
    ON professional_profiles (latitude, longitude) WHERE active;
CREATE INDEX IF NOT EXISTS idx_professional_profiles_lower_headline_trgm
    ON professional_profiles USING GIN (LOWER(headline) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_professional_profiles_lower_skills_trgm
    ON professional_profiles USING GIN (LOWER(COALESCE(skills, '')) gin_trgm_ops);

CREATE TABLE IF NOT EXISTS professional_services (
    id          BIGSERIAL PRIMARY KEY,
    profile_id  BIGINT         NOT NULL,
    title       VARCHAR(80)    NOT NULL,
    description VARCHAR(500),
    price_from  NUMERIC(12, 2),
    price_unit  VARCHAR(8)     NOT NULL DEFAULT 'JOB',
    active      BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_professional_services_profile FOREIGN KEY (profile_id)
        REFERENCES professional_profiles (id) ON DELETE CASCADE,
    CONSTRAINT chk_professional_services_unit CHECK (price_unit IN ('HOUR', 'JOB', 'VISIT')),
    CONSTRAINT chk_professional_services_price CHECK (price_from IS NULL OR price_from >= 0)
);
CREATE INDEX IF NOT EXISTS idx_professional_services_profile ON professional_services (profile_id) WHERE active;
CREATE INDEX IF NOT EXISTS idx_professional_services_lower_title_trgm
    ON professional_services USING GIN (LOWER(title) gin_trgm_ops);

CREATE TABLE IF NOT EXISTS service_hires (
    id                      BIGSERIAL PRIMARY KEY,
    profile_id              BIGINT        NOT NULL,
    client_id               BIGINT        NOT NULL,
    professional_service_id BIGINT,
    description             VARCHAR(1000) NOT NULL,
    address                 VARCHAR(255),
    latitude                NUMERIC(9, 6),
    longitude               NUMERIC(9, 6),
    scheduled_for           TIMESTAMP,
    agreed_price            NUMERIC(12, 2),
    status                  VARCHAR(10)   NOT NULL DEFAULT 'PENDING',
    cancelled_by            VARCHAR(12),
    response_note           VARCHAR(500),
    created_at              TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at            TIMESTAMP,
    completed_at            TIMESTAMP,
    cancelled_at            TIMESTAMP,
    CONSTRAINT fk_service_hires_profile FOREIGN KEY (profile_id) REFERENCES professional_profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_service_hires_client FOREIGN KEY (client_id) REFERENCES clients (id) ON DELETE CASCADE,
    CONSTRAINT fk_service_hires_service FOREIGN KEY (professional_service_id)
        REFERENCES professional_services (id) ON DELETE SET NULL,
    CONSTRAINT chk_service_hires_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_service_hires_cancelled_by CHECK (cancelled_by IS NULL OR cancelled_by IN ('CLIENT', 'PROFESSIONAL')),
    CONSTRAINT chk_service_hires_location CHECK ((latitude IS NULL) = (longitude IS NULL)),
    CONSTRAINT chk_service_hires_price CHECK (agreed_price IS NULL OR agreed_price >= 0)
);
CREATE INDEX IF NOT EXISTS idx_service_hires_profile_status ON service_hires (profile_id, status);
CREATE INDEX IF NOT EXISTS idx_service_hires_client ON service_hires (client_id, created_at DESC);

CREATE TABLE IF NOT EXISTS service_hire_reviews (
    id         BIGSERIAL PRIMARY KEY,
    hire_id    BIGINT        NOT NULL,
    profile_id BIGINT        NOT NULL,
    client_id  BIGINT        NOT NULL,
    rating     SMALLINT      NOT NULL,
    comment    VARCHAR(1000),
    created_at TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_service_hire_reviews_hire UNIQUE (hire_id),
    CONSTRAINT fk_service_hire_reviews_hire FOREIGN KEY (hire_id) REFERENCES service_hires (id) ON DELETE CASCADE,
    CONSTRAINT fk_service_hire_reviews_profile FOREIGN KEY (profile_id)
        REFERENCES professional_profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_service_hire_reviews_client FOREIGN KEY (client_id) REFERENCES clients (id) ON DELETE CASCADE,
    CONSTRAINT chk_service_hire_reviews_rating CHECK (rating BETWEEN 1 AND 5)
);
CREATE INDEX IF NOT EXISTS idx_service_hire_reviews_profile ON service_hire_reviews (profile_id, created_at DESC);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'vector') THEN
        CREATE EXTENSION IF NOT EXISTS vector;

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
    ELSE
        RAISE WARNING 'pgvector no esta instalado: professional_embeddings no se creo y la busqueda de profesionales queda solo por texto. Instala pgvector y corre db/manual/enable_pgvector.sql';
    END IF;
END $$;
