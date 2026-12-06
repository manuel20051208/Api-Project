package com.apiproject.services.general;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Pone un lock_timeout SOLO a la transaccion de la compra (set_config(..., true) = SET LOCAL).
 * Sin esto, con mucho trafico sobre un mismo producto, las compras esperan el bloqueo sin limite
 * y ocupan conexiones del pool (la app se "congela"). Con el limite, Postgres corta con 55P03 y
 * respondemos 503 + Retry-After.
 */
@Component
public class PurchaseLockTimeout {

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${app.purchase.lock-timeout-ms:3000}")
    private long lockTimeoutMs;

    /** Debe llamarse dentro de la transaccion de la compra, antes de cualquier bloqueo. */
    public void apply() {
        entityManager.createNativeQuery("SELECT set_config('lock_timeout', :timeout, true)")
                .setParameter("timeout", lockTimeoutMs + "ms")
                .getSingleResult();
    }
}
