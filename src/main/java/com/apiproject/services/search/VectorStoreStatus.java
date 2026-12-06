package com.apiproject.services.search;

import com.apiproject.repositories.search.ProductEmbeddingRepository;
import com.apiproject.services.search.embedding.EmbeddingClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Si la busqueda semantica se puede usar: tabla product_embeddings (pgvector instalado cuando corrio
 * V25) + proveedor de embeddings configurado. Se consulta la BD una vez y se cachea; el reindexado
 * periodico la vuelve a mirar ({@link #refresh()}), asi que activar pgvector no exige reiniciar.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VectorStoreStatus {

    private final ProductEmbeddingRepository embeddingRepository;
    private final EmbeddingClient embeddingClient;

    private volatile Boolean tableExists;

    /** pgvector + tabla + proveedor de embeddings. */
    public boolean semanticEnabled() {
        return embeddingClient.isEnabled() && tableExists();
    }

    // Comprobamos si esta disponible la tabla de vectores.
    public boolean tableExists() {
        Boolean cached = tableExists;
        if (cached == null) {
            cached = refresh();
        }
        return cached;
    }

    // Revisamos otra vez el estado cuando puede haber cambiado la BD.
    public boolean refresh() {
        boolean exists;
        try {
            exists = embeddingRepository.tableExists();
        } catch (DataAccessException ex) {
            log.warn("No se pudo comprobar product_embeddings: {}", ex.getMessage());
            exists = false;
        }
        if (tableExists == null || tableExists != exists) {
            log.info(exists ? "pgvector disponible: busqueda semantica habilitada si hay proveedor de embeddings"
                    : "Sin tabla product_embeddings (pgvector no instalado): busqueda solo por texto");
        }
        tableExists = exists;
        return exists;
    }
}
