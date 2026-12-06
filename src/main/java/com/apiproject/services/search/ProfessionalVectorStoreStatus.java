package com.apiproject.services.search;

import com.apiproject.repositories.search.ProfessionalEmbeddingRepository;
import com.apiproject.services.search.embedding.EmbeddingClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** Estado independiente: la tabla de productos puede existir aunque falte la de profesionales. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProfessionalVectorStoreStatus {
    private final ProfessionalEmbeddingRepository repository;
    private final EmbeddingClient embeddingClient;
    private volatile Boolean tableExists;

    // Activamos la rama semantica solo con proveedor y tabla disponibles.
    public boolean semanticEnabled() {
        return embeddingClient.isEnabled() && tableExists();
    }

    // Comprobamos si la migracion de vectores ya esta aplicada.
    public boolean tableExists() {
        Boolean cached = tableExists;
        return cached == null ? refresh() : cached;
    }

    // Volvemos a consultar el estado de la tabla despues de cambios en la BD.
    public boolean refresh() {
        try {
            tableExists = repository.tableExists();
        } catch (DataAccessException ex) {
            log.warn("No se pudo comprobar professional_embeddings: {}", ex.getMessage());
            tableExists = false;
        }
        return tableExists;
    }
}
