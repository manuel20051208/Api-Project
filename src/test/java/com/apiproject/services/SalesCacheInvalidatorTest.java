package com.apiproject.services;

import com.apiproject.config.CacheConstants;
import com.apiproject.services.general.SalesCacheInvalidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Registrar una compra limpia las caches de ventas DESPUES del commit: si se limpiaran antes, una lectura
 * concurrente previa al commit volveria a cachear los datos sin la compra (bug: "la cache no se actualiza").
 */
class SalesCacheInvalidatorTest {

    private final ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager();
    private final SalesCacheInvalidator invalidator = new SalesCacheInvalidator(cacheManager);

    @AfterEach
    void cleanSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void dentroDeUnaTransaccion_limpiaSoloAlHacerCommit() {
        Cache dashboard = cacheManager.getCache(CacheConstants.DASHBOARD);
        dashboard.put("7-null-null", "dashboard viejo");
        TransactionSynchronizationManager.initSynchronization();

        invalidator.clearSalesCachesAfterCommit();
        assertNotNull(dashboard.get("7-null-null"), "antes del commit no se toca la cache");

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertNull(dashboard.get("7-null-null"), "tras el commit la cache queda limpia");
    }

    @Test
    void conRollback_laCacheQuedaIntacta() {
        Cache history = cacheManager.getCache(CacheConstants.CLIENT_HISTORY);
        history.put(5L, "historial");
        TransactionSynchronizationManager.initSynchronization();

        invalidator.clearSalesCachesAfterCommit();
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertNotNull(history.get(5L));
    }

    @Test
    void sinTransaccion_limpiaAlInstante() {
        Cache rankings = cacheManager.getCache(CacheConstants.BEST_CLIENTS);
        rankings.put("7-null-null", "ranking viejo");

        invalidator.clearSalesCachesAfterCommit();

        assertNull(rankings.get("7-null-null"));
    }
}
