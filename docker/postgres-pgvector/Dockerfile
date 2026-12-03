# Postgres 16 alpine + pgvector, para activar la busqueda semantica (V25) en la VM.
# Alpine (musl) como la imagen actual postgres:16-alpine: el volumen de datos sirve tal cual, sin
# cambios de collation (pasar a la imagen oficial pgvector/pgvector, que es Debian/glibc, obligaria a REINDEX).
# La construye y publica el CI (ghcr.io/manuel20051208/api-project-db:pg16-pgvector); la VM no compila nada.
# Para activarla: DB_IMAGE en el .env de la VM (ver docker-compose.yml) y despues correr
# src/main/resources/db/manual/enable_pgvector.sql.
FROM postgres:16-alpine

ARG PGVECTOR_VERSION=v0.8.0

# with_llvm=no: sin bitcode para JIT, asi no hace falta clang/llvm (que ademas debe coincidir con el
# que compilo Postgres). OPTFLAGS="": sin -march=native, el binario sirve en cualquier CPU x86-64/arm64.
RUN apk add --no-cache --virtual .pgvector-build-deps build-base git \
    && git clone --depth 1 --branch "${PGVECTOR_VERSION}" https://github.com/pgvector/pgvector.git /tmp/pgvector \
    && make -C /tmp/pgvector OPTFLAGS="" with_llvm=no \
    && make -C /tmp/pgvector install with_llvm=no \
    && rm -rf /tmp/pgvector \
    && apk del .pgvector-build-deps
