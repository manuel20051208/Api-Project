package com.apiproject.services.general;

import com.apiproject.config.AfterCommit;
import com.apiproject.config.CacheConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Limpia las caches que dependen de las ventas (historial del cliente, dashboard, resumenes, busqueda de
 * ventas y rankings) DESPUES del commit de la compra/cancelacion. Antes se hacia con @CacheEvict en el
 * mismo metodo @Transactional, que corria antes del commit: una lectura en esa ventana volvia a cachear
 * los datos sin la compra nueva.
 */
@Component
@RequiredArgsConstructor
public class SalesCacheInvalidator {

    static final List<String> SALES_CACHES = List.of(
            CacheConstants.CLIENT_HISTORY,
            CacheConstants.DASHBOARD,
            CacheConstants.SALES,
            CacheConstants.SALE_SUMMARY,
            CacheConstants.BEST_CLIENTS,
            CacheConstants.BEST_PRODUCTS);

    private final CacheManager cacheManager;

    public void clearSalesCachesAfterCommit() {
        AfterCommit.run(() -> SALES_CACHES.forEach(this::clear));
    }

    private void clear(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }
}
