package com.apiproject.services.search;

import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.repositories.search.ProductEmbeddingRepository;
import com.apiproject.repositories.search.ProductSearchRepository;
import com.apiproject.repositories.search.ProductSearchRepository.Key;
import com.apiproject.services.search.embedding.EmbeddingClient;
import com.apiproject.services.search.embedding.EmbeddingUnavailableException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Busqueda hibrida: semantica (pgvector) + texto (pg_trgm) fusionadas con {@link RankFusion}.
 * <ul>
 *   <li>Cada rama trae hasta {@code CANDIDATES} candidatos (mas que el limit: la fusion reordena).</li>
 *   <li>El vector de la consulta se cachea (Caffeine, 1 h, 1000 consultas): las busquedas se repiten
 *       mucho y cada embedding cuesta una llamada al proveedor.</li>
 *   <li>Degrada sin romper: sin pgvector, sin proveedor, o si el proveedor falla en esta consulta,
 *       responde solo con texto.</li>
 * </ul>
 */
@Slf4j
@Service
public class HybridProductSearchEngine implements ProductSearchEngine {

    static final int CANDIDATES = 50;

    private final ProductSearchRepository searchRepository;
    private final ProductEmbeddingRepository embeddingRepository;
    private final EmbeddingClient embeddingClient;
    private final VectorStoreStatus vectorStoreStatus;
    private final double minSimilarity;
    /**
     * La consulta vectorial va en su propia transaccion (y conexion): necesita SET LOCAL hnsw.ef_search y,
     * si falla, en Postgres dejaria abortada la transaccion de quien llama y tambien fallaria la de texto.
     */
    private final TransactionTemplate vectorTx;

    private final Cache<String, float[]> queryVectors = Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(Duration.ofHours(1))
            .build();

    public HybridProductSearchEngine(ProductSearchRepository searchRepository,
                                     ProductEmbeddingRepository embeddingRepository,
                                     EmbeddingClient embeddingClient,
                                     VectorStoreStatus vectorStoreStatus,
                                     PlatformTransactionManager transactionManager,
                                     @Value("${app.search.min-similarity:0.30}") double minSimilarity) {
        this.searchRepository = searchRepository;
        this.embeddingRepository = embeddingRepository;
        this.embeddingClient = embeddingClient;
        this.vectorStoreStatus = vectorStoreStatus;
        this.minSimilarity = minSimilarity;
        this.vectorTx = new TransactionTemplate(transactionManager);
        this.vectorTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.vectorTx.setReadOnly(true);
    }

    @Override
    // Avisamos si la rama semantica esta disponible.
    public boolean semanticAvailable() {
        return vectorStoreStatus.semanticEnabled();
    }

    @Override
    // Combinamos candidatos de texto y vectores; cargamos las tarjetas despues de ordenarlos.
    public List<ProductSearchHitDTO> search(String query, Collection<Long> adminIds, int limit) {
        return search(query, adminIds, limit, "ALL", null);
    }

    @Override
    // Combinamos candidatos de texto y vectores; cargamos las tarjetas despues de ordenarlos.
    public List<ProductSearchHitDTO> search(String query, Collection<Long> adminIds, int limit,
                                             String productType, String category) {
        if (adminIds != null && adminIds.isEmpty()) {
            return List.of();
        }
        int candidates = Math.max(limit, CANDIDATES);
        List<Key> semantic = semanticRanking(query, adminIds, candidates, productType, category);
        List<Key> text = searchRepository.textSearch(query, adminIds, candidates, productType, category).stream()
                .map(m -> new Key(m.productType(), m.productId()))
                .toList();

        List<RankFusion.Fused> fused = RankFusion.fuse(semantic, text, limit);
        Map<Key, ProductSearchHitDTO> cards = searchRepository.cards(fused.stream().map(RankFusion.Fused::key).toList());

        List<ProductSearchHitDTO> out = new ArrayList<>(fused.size());
        for (RankFusion.Fused f : fused) {
            ProductSearchHitDTO c = cards.get(f.key());
            if (c == null) {
                continue; // se borro entre la busqueda y la carga
            }
            out.add(new ProductSearchHitDTO(c.productType(), c.productId(), c.name(), c.category(), c.description(),
                    c.price(), c.stock(), c.imageUrl(), c.adminId(), c.businessName(), f.score(), f.matchedBy()));
        }
        return out;
    }

    private List<Key> semanticRanking(String query, Collection<Long> adminIds, int k,
                                      String productType, String category) {
        if (!vectorStoreStatus.semanticEnabled()) {
            return List.of();
        }
        try {
            float[] vector = queryVectors.get(query.toLowerCase(Locale.ROOT), embeddingClient::embedQuery);
            List<ProductEmbeddingRepository.VectorMatch> matches =
                    vectorTx.execute(status -> embeddingRepository.nearest(vector, adminIds, k, minSimilarity,
                            productType, category));
            return matches == null ? List.of() : matches.stream()
                    .map(m -> new Key(m.productType(), m.productId()))
                    .toList();
        } catch (EmbeddingUnavailableException | DataAccessException ex) {
            log.warn("Busqueda semantica no disponible para esta consulta, sigue solo con texto: {}", ex.getMessage());
            return List.of();
        }
    }
}
