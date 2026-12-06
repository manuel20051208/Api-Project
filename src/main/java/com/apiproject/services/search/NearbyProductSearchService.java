package com.apiproject.services.search;

import com.apiproject.DTOs.Search.NearbyProductStoreDTO;
import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.repositories.general.StoreLocatorRepository;
import com.apiproject.repositories.projection.NearbyStoreProjection;
import com.apiproject.repositories.projection.StorePhoneProjection;
import com.apiproject.services.general.StoreLocatorService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Busca productos entre tiendas cercanas y combina relevancia con distancia. */
@Service
@RequiredArgsConstructor
public class NearbyProductSearchService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 25;
    private static final int DEFAULT_PRODUCTS_PER_STORE = 3;
    private static final int MAX_PRODUCTS_PER_STORE = 10;
    private static final int MAX_NEARBY_STORES = 50;
    private static final int MAX_SEARCH_HITS = 200;

    private final StoreLocatorService storeLocatorService;
    private final ProductSearchEngine productSearchEngine;
    private final StoreLocatorRepository storeLocatorRepository;

    @Transactional(readOnly = true)
    // Buscamos coincidencias en tiendas dentro del radio y ajustamos el orden por distancia.
    public List<NearbyProductStoreDTO> search(String q, Double lat, Double lng, Double radiusKm,
                                               Integer limit, Integer productsPerStore) {
        return search(q, lat, lng, radiusKm, limit, productsPerStore, null, null);
    }

    @Transactional(readOnly = true)
    // Buscamos coincidencias en tiendas dentro del radio y ajustamos el orden por distancia.
    public List<NearbyProductStoreDTO> search(String q, Double lat, Double lng, Double radiusKm,
                                               Integer limit, Integer productsPerStore,
                                               String productType, String category) {
        String query = ProductSearchService.normalizeQuery(q); // mismas reglas que /api/search/products
        StoreLocatorService.validateCoordinates(lat, lng);
        String type = ProductSearchService.normalizeProductType(productType);
        String normalizedCategory = ProductSearchService.normalizeCategory(category);
        int storeLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (storeLimit < 1 || storeLimit > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_LIMIT);
        }
        int productLimit = productsPerStore == null ? DEFAULT_PRODUCTS_PER_STORE : productsPerStore;
        if (productLimit < 1 || productLimit > MAX_PRODUCTS_PER_STORE) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "productsPerStore debe estar entre 1 y " + MAX_PRODUCTS_PER_STORE);
        }

        // El localizador valida el radio y reduce las tiendas con caja geografica y Haversine.
        List<NearbyStoreProjection> stores = storeLocatorService.findNearbyProjections(
                lat, lng, radiusKm, MAX_NEARBY_STORES);
        if (stores.isEmpty()) {
            return List.of();
        }

        List<Long> adminIds = stores.stream().map(NearbyStoreProjection::getAdminId).toList();
        int hitLimit = Math.min(MAX_SEARCH_HITS, stores.size() * productLimit * 4);
        List<ProductSearchHitDTO> hits = productType == null && category == null
                ? productSearchEngine.search(query, adminIds, hitLimit)
                : productSearchEngine.search(query, adminIds, hitLimit, type, normalizedCategory);
        Map<Long, List<ProductSearchHitDTO>> hitsByAdmin = new HashMap<>();
        for (ProductSearchHitDTO hit : hits) {
            if (adminIds.contains(hit.adminId())) {
                List<ProductSearchHitDTO> matches = hitsByAdmin.computeIfAbsent(hit.adminId(), ignored -> new ArrayList<>());
                matches.add(hit);
            }
        }
        if (hitsByAdmin.isEmpty()) {
            return List.of();
        }

        Map<Long, String> phones = new HashMap<>();
        for (StorePhoneProjection phone : storeLocatorRepository.findPhonesByAdminIds(hitsByAdmin.keySet())) {
            if (phone.getPhone() != null) {
                phones.put(phone.getAdminId(), phone.getPhone().toString());
            }
        }
        double radius = radiusKm == null ? StoreLocatorService.DEFAULT_RADIUS_KM : radiusKm;
        return stores.stream()
                .filter(store -> hitsByAdmin.containsKey(store.getAdminId()))
                .map(store -> rank(store, hitsByAdmin.get(store.getAdminId()), phones.get(store.getAdminId()), radius,
                        productLimit))
                .sorted(Comparator.comparingDouble(RankedStore::rawScore).reversed()
                        .thenComparing(ranked -> ranked.dto().distanceKm())
                        .thenComparing(ranked -> ranked.dto().adminId()))
                .limit(storeLimit)
                .map(RankedStore::dto)
                .toList();
    }

    private static RankedStore rank(NearbyStoreProjection store, List<ProductSearchHitDTO> matches,
                                    String phone, double radius, int productLimit) {
        double relevance = matches.getFirst().score();
        for (int i = 1; i < Math.min(matches.size(), productLimit); i++) {
            relevance += 0.1 * matches.get(i).score();
        }
        double rankScore = relevance / (1 + store.getDistanceKm() / radius);
        Map<String, Long> frequencies = new HashMap<>();
        for (ProductSearchHitDTO match : matches) {
            if (match.category() != null) {
                frequencies.merge(match.category(), 1L, Long::sum);
            }
        }
        List<String> categories = frequencies.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey).toList();
        NearbyProductStoreDTO dto = new NearbyProductStoreDTO(store.getAdminId(), store.getBusinessName(), store.getPhoto(),
                store.getAddress(), phone, store.getLatitude(), store.getLongitude(),
                BigDecimal.valueOf(store.getDistanceKm()).setScale(2, RoundingMode.HALF_UP),
                round4(relevance), round4(rankScore), List.copyOf(matches.subList(0, Math.min(matches.size(), productLimit))),
                matches.size(), categories);
        return new RankedStore(dto, rankScore);
    }

    private record RankedStore(NearbyProductStoreDTO dto, double rawScore) {}

    private static double round4(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
