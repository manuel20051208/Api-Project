package com.apiproject.services.databasefunctions;

import com.apiproject.DTOs.General.ProductResponseDTO;
import com.apiproject.config.CacheConstants;
import com.apiproject.repositories.general.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachePut;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
// Refrescamos los rankings y caches de productos fuera de las peticiones para que las consultas frecuentes respondan rapido.
public class MaterializedViewRefreshService {

    private final JdbcTemplate jdbcTemplate;
    private final ProductRepository productRepository;
    private final CacheManager cacheManager;

    @Scheduled(fixedDelay = 5 * 60 * 1000)
    // Refrescamos el ranking materializado para que el dashboard lea resultados preparados.
    public void refreshTopProductsView() {
        // Nota: no se puede ejecutar dos queries en un execute, te lanzara un exception (Lo probé en spring boot 3.5.16)
        jdbcTemplate.execute(
                "REFRESH MATERIALIZED VIEW CONCURRENTLY public.three_best_products"
        );

        jdbcTemplate.execute(
                "REFRESH MATERIALIZED VIEW CONCURRENTLY public.three_best_clients"
        );

        // Los rankings sin rango leen estas vistas: si una compra evicto la cache antes del refresh,
        // la siguiente lectura guardo el ranking viejo por 10 min. Se limpia tras cada refresh.
        clearCache(CacheConstants.BEST_PRODUCTS);
        clearCache(CacheConstants.BEST_CLIENTS);
    }

    private void clearCache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache != null) {
            cache.clear();
        }
    }

    @Scheduled(
            initialDelay = 0,
            fixedDelayString = "${app.cache.refresh-ms:20000}"
    )
    @CachePut(
            value = CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES,
            key = "'all'"
    )
    @Transactional(readOnly = true)
    // Renovamos el cache de productos para no servir un catalogo viejo.
    public List<ProductResponseDTO> refreshClientProductsCache() {
        return productRepository.findAllActiveWithImages()
                .stream()
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }
}
