package com.apiproject.services.search;

import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.repositories.search.ProductEmbeddingRepository;
import com.apiproject.repositories.search.ProductEmbeddingRepository.StoredEmbedding;
import com.apiproject.repositories.search.ProductSearchRepository;
import com.apiproject.repositories.search.ProductSearchRepository.IndexSource;
import com.apiproject.services.auth.OpaqueTokens;
import com.apiproject.services.search.embedding.EmbeddingClient;
import com.apiproject.services.search.embedding.EmbeddingUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mantiene product_embeddings al dia.
 * <ul>
 *   <li>{@link #reindex}: un producto, despues de crearlo/editarlo/darlo de baja (evento AFTER_COMMIT).</li>
 *   <li>{@link #backfill}: cada {@code SEARCH_BACKFILL_INTERVAL_MS} recorre el catalogo activo y embebe lo
 *       que falta o cambio (productos de antes de V25, fallos del proveedor, cambio de modelo) y borra los
 *       vectores de productos dados de baja. Con tope por corrida para no gastar de golpe.</li>
 * </ul>
 * Solo se llama al proveedor si cambio el texto o el modelo ({@code content_hash}): editar el precio o
 * el stock no cuesta un embedding. Un fallo del proveedor nunca rompe la operacion del admin.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductEmbeddingIndexer {

    static final int PAGE_SIZE = 200;

    private final ProductSearchRepository searchRepository;
    private final ProductEmbeddingRepository embeddingRepository;
    private final EmbeddingClient embeddingClient;
    private final VectorStoreStatus vectorStoreStatus;

    private final AtomicBoolean backfillRunning = new AtomicBoolean(false);

    @Value("${app.search.backfill-max-per-run:500}")
    private int maxEmbeddingsPerRun;

    /** Texto que se embebe: nombre, categoria y descripcion (cortada a 1000 caracteres). */
    static String documentText(IndexSource s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.name() == null ? "" : s.name().trim());
        if (StringUtils.hasText(s.category())) {
            sb.append("\nCategoria: ").append(s.category().trim());
        }
        if (ProductSearchHitDTO.SECOND_HAND.equals(s.productType())) {
            sb.append("\nProducto de segunda mano (usado)");
        }
        if (StringUtils.hasText(s.description())) {
            String d = s.description().trim().replaceAll("\\s+", " ");
            sb.append('\n').append(d.length() > 1000 ? d.substring(0, 1000) : d);
        }
        return sb.toString();
    }

    String contentHash(String text) {
        return OpaqueTokens.sha256(embeddingClient.model() + "|" + embeddingClient.dimensions() + "|" + text);
    }

    /** Un producto. Devuelve true si llamo al proveedor. Errores del proveedor: log y la pasada periodica lo reintenta. */
    public boolean reindex(String productType, Long productId) {
        if (!vectorStoreStatus.semanticEnabled()) {
            return false;
        }
        IndexSource source = searchRepository.indexSource(productType, productId);
        if (source == null || !source.active()) {
            embeddingRepository.delete(productType, productId);
            return false;
        }
        String text = documentText(source);
        String hash = contentHash(text);
        StoredEmbedding stored = embeddingRepository.find(productType, productId);
        if (stored != null && hash.equals(stored.contentHash())) {
            return false;
        }
        try {
            float[] vector = embeddingClient.embedDocuments(List.of(text)).getFirst();
            embeddingRepository.upsert(productType, productId, vector, hash, embeddingClient.model());
            return true;
        } catch (EmbeddingUnavailableException ex) {
            log.warn("No se pudo embeber {} {}: {} (se reintenta en la pasada periodica)",
                    productType, productId, ex.getMessage());
            return false;
        }
    }

    /** Reindexado de todo el catalogo activo de una tienda (POST /api/search/reindex). En otro hilo. */
    @Async
    public void reindexStoreAsync(Long adminId) {
        int embedded = run(adminId, Integer.MAX_VALUE);
        log.info("Reindexado de la tienda {}: {} productos embebidos", adminId, embedded);
    }

    @Scheduled(initialDelayString = "${app.search.backfill-initial-delay-ms:60000}",
            fixedDelayString = "${app.search.backfill-interval-ms:600000}")
    // Completamos vectores faltantes y quitamos los de productos que ya no deben aparecer.
    public void backfill() {
        vectorStoreStatus.refresh();
        if (!vectorStoreStatus.semanticEnabled()) {
            return;
        }
        int deleted = searchRepository.deleteOrphanEmbeddings();
        int embedded = run(null, maxEmbeddingsPerRun);
        if (embedded > 0 || deleted > 0) {
            log.info("Reindexado de busqueda: {} embebidos, {} borrados", embedded, deleted);
        }
    }

    /**
     * Recorre el catalogo activo por paginas y embebe en lotes lo que falta o cambio, hasta {@code budget}
     * llamadas. Una sola corrida a la vez (el reindexado de una tienda y el periodico no se pisan).
     */
    int run(Long adminId, int budget) {
        if (!vectorStoreStatus.semanticEnabled() || !backfillRunning.compareAndSet(false, true)) {
            return 0;
        }
        int embedded = 0;
        try {
            for (String type : List.of(ProductSearchHitDTO.NEW, ProductSearchHitDTO.SECOND_HAND)) {
                long afterId = 0;
                while (embedded < budget) {
                    List<IndexSource> page = searchRepository.activePage(type, afterId, PAGE_SIZE, adminId);
                    if (page.isEmpty()) {
                        break;
                    }
                    afterId = page.getLast().productId();
                    embedded += embedStale(page, budget - embedded);
                }
            }
        } catch (EmbeddingUnavailableException ex) {
            log.warn("Reindexado interrumpido: {} (se reintenta en la proxima pasada)", ex.getMessage());
        } finally {
            backfillRunning.set(false);
        }
        return embedded;
    }

    private int embedStale(List<IndexSource> page, int budget) {
        List<IndexSource> stale = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        // toda la pagina es del mismo tipo (run recorre un tipo a la vez)
        Map<Long, String> stored = embeddingRepository.hashes(page.getFirst().productType(),
                page.stream().map(IndexSource::productId).toList());
        for (IndexSource s : page) {
            if (stale.size() >= budget) {
                break;
            }
            String text = documentText(s);
            String hash = contentHash(text);
            if (!hash.equals(stored.get(s.productId()))) {
                stale.add(s);
                texts.add(text);
                hashes.add(hash);
            }
        }
        if (stale.isEmpty()) {
            return 0;
        }
        List<float[]> vectors = embeddingClient.embedDocuments(texts);
        for (int i = 0; i < stale.size(); i++) {
            embeddingRepository.upsert(stale.get(i).productType(), stale.get(i).productId(),
                    vectors.get(i), hashes.get(i), embeddingClient.model());
        }
        return stale.size();
    }
}
