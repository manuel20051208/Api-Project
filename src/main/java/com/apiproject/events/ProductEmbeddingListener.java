package com.apiproject.events;

import com.apiproject.services.search.ProductEmbeddingIndexer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Recalcula el embedding de un producto despues del commit (si la transaccion se deshizo no hay
 * nada que indexar) y en otro hilo: crear/editar un producto no espera al proveedor de embeddings.
 * Nunca relanza: si falla, la pasada periodica de {@link ProductEmbeddingIndexer#backfill} lo arregla.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProductEmbeddingListener {

    private final ProductEmbeddingIndexer indexer;

    // Actualizamos la busqueda solo cuando el cambio del producto ya hizo commit.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProductChanged(ProductContentChangedEvent event) {
        try {
            indexer.reindex(event.productType(), event.productId());
        } catch (RuntimeException ex) {
            log.warn("No se pudo reindexar {} {} para la busqueda", event.productType(), event.productId(), ex);
        }
    }
}
