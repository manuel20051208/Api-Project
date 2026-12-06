package com.apiproject.services.search;

import com.apiproject.repositories.search.ProfessionalEmbeddingRepository;
import com.apiproject.repositories.search.ProfessionalSearchRepository;
import com.apiproject.repositories.search.ProfessionalSearchRepository.IndexSource;
import com.apiproject.services.auth.OpaqueTokens;
import com.apiproject.services.search.embedding.EmbeddingClient;
import com.apiproject.services.search.embedding.EmbeddingUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Mantiene un vector por perfil; solo se vuelve a pedir si cambia el texto o el modelo. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfessionalEmbeddingIndexer {
    private static final int PAGE_SIZE = 200;
    private final ProfessionalSearchRepository searchRepository;
    private final ProfessionalEmbeddingRepository embeddingRepository;
    private final EmbeddingClient embeddingClient;
    private final ProfessionalVectorStoreStatus status;
    private final AtomicBoolean running = new AtomicBoolean();

    @Value("${app.search.backfill-max-per-run:500}")
    private int maxPerRun;

    // Actualizamos el vector solo si cambio el contenido del perfil.
    public boolean reindex(Long profileId) {
        if (!status.semanticEnabled()) return false;
        IndexSource source = searchRepository.indexSource(profileId);
        if (source == null || !source.active()) {
            embeddingRepository.delete(profileId);
            return false;
        }
        String text = documentText(source);
        String hash = contentHash(text);
        if (hash.equals(embeddingRepository.hashes(List.of(profileId)).get(profileId))) return false;
        try {
            embeddingRepository.upsert(profileId, embeddingClient.embedDocuments(List.of(text)).getFirst(),
                    hash, embeddingClient.model());
            return true;
        } catch (EmbeddingUnavailableException ex) {
            log.warn("No se pudo embeber el profesional {}: {}", profileId, ex.getMessage());
            return false;
        }
    }

    /** Orden estable: cambios de precio o disponibilidad no gastan un embedding nuevo. */
    static String documentText(IndexSource source) {
        return String.join("\n", safe(source.displayName()), safe(source.headline()), safe(source.category()),
                safe(source.skills()), safe(source.bio()), safe(source.offerings()));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private String contentHash(String text) {
        return OpaqueTokens.sha256(embeddingClient.model() + "|" + embeddingClient.dimensions() + "|" + text);
    }

    @Scheduled(initialDelayString = "${app.search.backfill-initial-delay-ms:60000}",
            fixedDelayString = "${app.search.backfill-interval-ms:600000}")
    // Rellenamos vectores pendientes para perfiles que deben aparecer en la busqueda.
    public void backfill() {
        status.refresh();
        if (!status.semanticEnabled()) return;
        int deleted = searchRepository.deleteOrphanEmbeddings();
        int embedded = run(maxPerRun);
        if (deleted > 0 || embedded > 0) log.info("Profesionales: {} embebidos, {} borrados", embedded, deleted);
    }

    int run(int budget) {
        if (!status.semanticEnabled() || !running.compareAndSet(false, true)) return 0;
        int embedded = 0;
        long afterId = 0;
        try {
            while (embedded < budget) {
                List<IndexSource> page = searchRepository.activePage(afterId, PAGE_SIZE);
                if (page.isEmpty()) break;
                afterId = page.getLast().id();
                Map<Long, String> hashes = embeddingRepository.hashes(page.stream().map(IndexSource::id).toList());
                List<IndexSource> stale = new ArrayList<>();
                List<String> texts = new ArrayList<>();
                List<String> newHashes = new ArrayList<>();
                for (IndexSource source : page) {
                    String text = documentText(source);
                    String hash = contentHash(text);
                    if (!hash.equals(hashes.get(source.id()))) {
                        stale.add(source); texts.add(text); newHashes.add(hash);
                        if (embedded + stale.size() >= budget) break;
                    }
                }
                if (!stale.isEmpty()) {
                    List<float[]> vectors = embeddingClient.embedDocuments(texts);
                    for (int i = 0; i < stale.size(); i++) {
                        embeddingRepository.upsert(stale.get(i).id(), vectors.get(i), newHashes.get(i), embeddingClient.model());
                    }
                    embedded += stale.size();
                }
            }
        } catch (EmbeddingUnavailableException ex) {
            log.warn("Reindexado de profesionales interrumpido: {}", ex.getMessage());
        } finally {
            running.set(false);
        }
        return embedded;
    }
}
