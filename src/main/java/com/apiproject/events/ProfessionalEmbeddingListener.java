package com.apiproject.events;

import com.apiproject.services.search.ProfessionalEmbeddingIndexer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Reindexa despues del commit y sin bloquear la edicion del perfil. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProfessionalEmbeddingListener {
    private final ProfessionalEmbeddingIndexer indexer;

    // Actualizamos la busqueda cuando el cambio del perfil ya quedo guardado.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProfessionalChanged(ProfessionalContentChangedEvent event) {
        try {
            indexer.reindex(event.profileId());
        } catch (RuntimeException ex) {
            log.warn("No se pudo reindexar el profesional {}", event.profileId(), ex);
        }
    }
}
