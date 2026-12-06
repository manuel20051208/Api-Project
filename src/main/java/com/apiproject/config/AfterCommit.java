package com.apiproject.config;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Ejecuta una accion cuando la transaccion actual hace commit (o al instante si no hay transaccion).
 * <p>
 * Se usa para invalidar caches tras una escritura: si se evicta ANTES del commit, una lectura concurrente
 * en esa ventana ve la BD vieja y vuelve a guardar los datos viejos en la cache (hasta que vencen, 10 min).
 * Si hay rollback la accion no corre, asi que tampoco se ensucia la cache con datos que nunca existieron.
 */
public final class AfterCommit {
    private AfterCommit() {
    }

    public static void run(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
