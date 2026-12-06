package com.apiproject.services.search;

import com.apiproject.DTOs.Professional.NearbyProfessionalDTO;
import com.apiproject.DTOs.Professional.NearbyProfessionalSearchResponseDTO;
import com.apiproject.DTOs.Professional.ProfessionalOfferingDTO;
import com.apiproject.repositories.search.ProductSearchRepository.Key;
import com.apiproject.repositories.search.ProfessionalEmbeddingRepository;
import com.apiproject.repositories.search.ProfessionalSearchRepository.Candidate;
import com.apiproject.repositories.search.ProfessionalSearchRepository.Trust;
import com.apiproject.repositories.search.ProfessionalSearchRepository;
import com.apiproject.services.general.StoreLocatorService;
import com.apiproject.services.professional.TrustMath;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Busca personas por cercania, relevancia y confianza verificada. */
@Slf4j
@Service
public class NearbyProfessionalSearchService {
    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 25;
    private static final int CANDIDATES = 50;
    private final ProfessionalSearchRepository searchRepository;
    private final ProfessionalEmbeddingRepository embeddingRepository;
    private final EmbeddingClient embeddingClient;
    private final ProfessionalVectorStoreStatus vectorStatus;
    private final TransactionTemplate vectorTx;
    private final double minSimilarity;
    private final Cache<String, float[]> queryVectors = Caffeine.newBuilder()
            .maximumSize(1000).expireAfterWrite(Duration.ofHours(1)).build();

    public NearbyProfessionalSearchService(ProfessionalSearchRepository searchRepository,
                                           ProfessionalEmbeddingRepository embeddingRepository,
                                           EmbeddingClient embeddingClient,
                                           ProfessionalVectorStoreStatus vectorStatus,
                                           PlatformTransactionManager transactionManager,
                                           @Value("${app.search.min-similarity:0.30}") double minSimilarity) {
        this.searchRepository = searchRepository;
        this.embeddingRepository = embeddingRepository;
        this.embeddingClient = embeddingClient;
        this.vectorStatus = vectorStatus;
        this.minSimilarity = minSimilarity;
        this.vectorTx = new TransactionTemplate(transactionManager);
        this.vectorTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.vectorTx.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    // Combinamos cercania, coincidencia del texto y confianza para ordenar profesionales.
    public NearbyProfessionalSearchResponseDTO search(String q, Double lat, Double lng, Double radiusKm,
                                                       Integer limit, String category, Boolean availableOnly,
                                                       Double minRating) {
        // q opcional: sin texto se listan todos los cercanos (modo NEARBY), ordenados por distancia y confianza
        String query = q == null || q.isBlank() ? null : ProductSearchService.normalizeQuery(q);
        StoreLocatorService.validateCoordinates(lat, lng);
        double radius = radiusKm == null ? 10 : radiusKm;
        if (!Double.isFinite(radius) || radius <= 0 || radius > 100)
            throw new ResponseStatusException(BAD_REQUEST, "radiusKm debe ser mayor que 0 y maximo 100");
        int max = limit == null ? DEFAULT_LIMIT : limit;
        if (max < 1 || max > MAX_LIMIT)
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y 25");
        String normalizedCategory = ProductSearchService.normalizeCategory(category);
        if (minRating != null && (!Double.isFinite(minRating) || minRating < 1 || minRating > 5))
            throw new ResponseStatusException(BAD_REQUEST, "minRating debe estar entre 1 y 5");

        // Caja conservadora junto a los polos y el antimeridiano; Haversine decide el circulo.
        double dLat = radius / 111.32;
        double cos = Math.cos(Math.toRadians(lat));
        double dLng = cos < 0.01 ? 180 : radius / (111.32 * cos);
        double minLng = lng - dLng, maxLng = lng + dLng;
        if (minLng < -180 || maxLng > 180) { minLng = -180; maxLng = 180; }
        List<Candidate> candidates = searchRepository.nearby(lat, lng, radius,
                Math.max(-90, lat - dLat), Math.min(90, lat + dLat), minLng, maxLng,
                normalizedCategory, Boolean.TRUE.equals(availableOnly));
        if (candidates.isEmpty()) return new NearbyProfessionalSearchResponseDTO(query, mode(query), List.of());

        List<Long> initialIds = candidates.stream().map(Candidate::id).toList();
        Map<Long, Trust> trust = searchRepository.trust(initialIds);
        List<Candidate> eligible = candidates.stream().filter(candidate -> {
            Trust stats = trust.get(candidate.id());
            return minRating == null || stats != null && stats.ratingAverage() != null
                    && stats.ratingAverage() >= minRating;
        }).toList();
        if (eligible.isEmpty()) return new NearbyProfessionalSearchResponseDTO(query, mode(query), List.of());
        List<Long> ids = eligible.stream().map(Candidate::id).toList();
        List<RankFusion.Fused> fused;
        String mode;
        if (query == null) {
            // sin texto todos tienen la misma relevancia: deciden distancia, confianza, zona y disponibilidad
            fused = ids.stream().map(id -> new RankFusion.Fused(new Key("PROFESSIONAL", id), 1.0, "NEARBY")).toList();
            mode = "NEARBY";
        } else {
            List<Long> text = searchRepository.textSearch(query, ids, Math.max(CANDIDATES, max));
            VectorResult vector = semanticRanking(query, ids, Math.max(CANDIDATES, max));
            fused = RankFusion.fuse(
                    vector.ids().stream().map(id -> new Key("PROFESSIONAL", id)).toList(),
                    text.stream().map(id -> new Key("PROFESSIONAL", id)).toList(), ids.size());
            mode = vector.used() ? "HYBRID" : "TEXT";
        }
        Map<Long, Candidate> byId = new HashMap<>();
        eligible.forEach(c -> byId.put(c.id(), c));
        Map<Long, List<ProfessionalOfferingDTO>> offerings =
                searchRepository.offerings(fused.stream().map(f -> f.key().productId()).toList());
        List<Ranked> ranked = new ArrayList<>();
        for (RankFusion.Fused match : fused) {
            Candidate candidate = byId.get(match.key().productId());
            if (candidate == null) continue;
            Trust stats = trust.getOrDefault(candidate.id(), new Trust(null, 0, 0));
            boolean withinArea = candidate.distanceKm() <= candidate.serviceRadiusKm().doubleValue();
            double score = rankScore(match.score(), candidate.distanceKm(), radius,
                    stats.ratingAverage(), stats.ratingCount(), withinArea, candidate.available());
            NearbyProfessionalDTO dto = new NearbyProfessionalDTO(candidate.id(), candidate.displayName(),
                    candidate.headline(), candidate.category(), candidate.photo(), candidate.phone(),
                    candidate.address(), candidate.latitude(), candidate.longitude(),
                    BigDecimal.valueOf(candidate.distanceKm()).setScale(2, RoundingMode.HALF_UP),
                    candidate.serviceRadiusKm(), withinArea, candidate.available(), candidate.hourlyRate(),
                    stats.ratingAverage(), stats.ratingCount(), stats.completedJobs(), round4(match.score()),
                    round4(score), match.matchedBy(), offerings.getOrDefault(candidate.id(), List.of()));
            ranked.add(new Ranked(dto, score, candidate.distanceKm()));
        }
        return new NearbyProfessionalSearchResponseDTO(query, mode,
                ranked.stream().sorted(Comparator.comparingDouble(Ranked::score).reversed()
                        .thenComparingDouble(Ranked::distance).thenComparing(r -> r.dto().profileId()))
                        .limit(max).map(Ranked::dto).toList());
    }

    static double rankScore(double relevance, double distanceKm, double radiusKm,
                            Double average, long count, boolean withinArea, boolean available) {
        return relevance / (1 + distanceKm / radiusKm) * TrustMath.rankingFactor(average, count)
                * (withinArea ? 1 : 0.85) * (available ? 1 : 0.9);
    }

    private String mode(String query) {
        if (query == null) return "NEARBY";
        return vectorStatus.semanticEnabled() ? "HYBRID" : "TEXT";
    }

    private VectorResult semanticRanking(String query, List<Long> ids, int k) {
        if (!vectorStatus.semanticEnabled()) return new VectorResult(List.of(), false);
        try {
            float[] vector = queryVectors.get(query.toLowerCase(Locale.ROOT), embeddingClient::embedQuery);
            List<Long> found = vectorTx.execute(tx -> embeddingRepository.nearest(vector, ids, k, minSimilarity));
            return new VectorResult(found == null ? List.of() : found, true);
        } catch (EmbeddingUnavailableException | DataAccessException ex) {
            log.warn("Busqueda semantica de profesionales no disponible: {}", ex.getMessage());
            return new VectorResult(List.of(), false);
        }
    }

    private static double round4(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private record VectorResult(List<Long> ids, boolean used) {}
    private record Ranked(NearbyProfessionalDTO dto, double score, double distance) {}
}
