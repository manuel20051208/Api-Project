package com.apiproject.services;

import com.apiproject.DTOs.General.PurchaseItemRequestDTO;
import com.apiproject.DTOs.General.PurchaseRequestDTO;
import com.apiproject.DTOs.General.PurchaseResponseDTO;
import com.apiproject.exceptions.IdempotencyKeyReusedException;
import com.apiproject.exceptions.InvalidIdempotencyKeyException;
import com.apiproject.exceptions.PurchaseBusyException;
import com.apiproject.services.general.PurchaseGuardService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compras concurrentes contra Postgres real (commits reales): idempotencia, lock_timeout que no
 * congela la app y el ultimo producto vendido una sola vez. Crea sus datos y los borra al final.
 */
@SpringBootTest(properties = "app.purchase.lock-timeout-ms=500")
class PurchaseConcurrencyFlowTest {

    @Autowired private PurchaseGuardService purchaseGuardService;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private JdbcTemplate jdbc;

    private long adminId;
    private long clientId;
    private long productId;

    @BeforeEach
    void seed() {
        String suffix = String.valueOf(System.nanoTime());
        adminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES (?, 'x') RETURNING id", Long.class,
                "concurrency-admin-" + suffix + "@test.local");
        clientId = jdbc.queryForObject(
                "INSERT INTO clients (full_name, email) VALUES ('Concurrente', ?) RETURNING id", Long.class,
                "concurrency-client-" + suffix + "@test.local");
        jdbc.update("INSERT INTO payment_cards (client_id, last_four) VALUES (?, '4242')", clientId);
        productId = jdbc.queryForObject(
                "INSERT INTO products (name, price, stock, category, id_users) VALUES ('Silla', 25, 5, 'Hogar', ?) RETURNING id",
                Long.class, adminId);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM sales WHERE client_id = ?", clientId);
        jdbc.update("DELETE FROM products WHERE id = ?", productId);
        jdbc.update("DELETE FROM clients WHERE id = ?", clientId);
        jdbc.update("DELETE FROM users WHERE id = ?", adminId);
    }

    private PurchaseRequestDTO cart(int quantity) {
        return new PurchaseRequestDTO(clientId, null, List.of(new PurchaseItemRequestDTO(productId, quantity)), null);
    }

    private int stock() {
        return jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, productId);
    }

    private int salesCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales WHERE client_id = ?", Integer.class, clientId);
    }

    @Test
    void mismaLlave_devuelveLaMismaCompra_yCobraUnaSolaVez() {
        String key = "pay-" + System.nanoTime();

        PurchaseResponseDTO first = purchaseGuardService.purchase(cart(2), clientId, key);
        PurchaseResponseDTO retry = purchaseGuardService.purchase(cart(2), clientId, key);

        assertEquals(first.saleId(), retry.saleId());
        assertEquals(first.totalAmount(), retry.totalAmount());
        assertEquals(3, stock());
        assertEquals(1, salesCount());
    }

    @Test
    void mismaLlave_conOtroCarrito_responde422_yNoCompra() {
        String key = "pay-" + System.nanoTime();
        purchaseGuardService.purchase(cart(1), clientId, key);

        assertThrows(IdempotencyKeyReusedException.class,
                () -> purchaseGuardService.purchase(cart(3), clientId, key));
        assertEquals(4, stock());
        assertEquals(1, salesCount());
    }

    @Test
    void llaveInvalida_responde400() {
        assertThrows(InvalidIdempotencyKeyException.class,
                () -> purchaseGuardService.purchase(cart(1), clientId, "corta"));
        assertEquals(5, stock());
    }

    @Test
    void productoBloqueadoPorOtraCompra_fallaRapidoConBusy_enVezDeCongelarse() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM products WHERE id = ? FOR UPDATE", Long.class, productId);
                locked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(locked.await(5, TimeUnit.SECONDS));

            long start = System.nanoTime();
            PurchaseBusyException busy = assertThrows(PurchaseBusyException.class,
                    () -> purchaseGuardService.purchase(cart(1), clientId, null));
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(elapsedMs < 3000, "espero ~500 ms, tardo " + elapsedMs);
            assertTrue(busy.getMessage().contains("Intenta nuevamente en 3 segundos"));
            release.countDown();
            holder.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
        assertEquals(5, stock());
        assertEquals(0, salesCount());
    }

    @Test
    void dosComprasDelUltimoProducto_soloUnaGana() throws Exception {
        jdbc.update("UPDATE products SET stock = 1 WHERE id = ?", productId);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<PurchaseResponseDTO>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return purchaseGuardService.purchase(cart(1), clientId, null);
                }));
            }
            start.countDown();

            int ok = 0;
            for (Future<PurchaseResponseDTO> result : results) {
                try {
                    result.get(10, TimeUnit.SECONDS);
                    ok++;
                } catch (ExecutionException e) {
                    // El perdedor ve stock 0 (409) o se rinde por lock_timeout (503): nunca vende de mas.
                    Throwable cause = e.getCause();
                    assertTrue(cause instanceof ResponseStatusException || cause instanceof PurchaseBusyException,
                            "fallo inesperado: " + cause);
                }
            }
            assertEquals(1, ok);
        } finally {
            executor.shutdownNow();
        }
        assertEquals(0, stock());
        assertEquals(1, salesCount());
    }
}
