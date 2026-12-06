package com.apiproject.services.general;

import com.apiproject.DTOs.General.PurchaseRequestDTO;
import com.apiproject.DTOs.General.PurchaseResponseDTO;
import com.apiproject.DTOs.General.ShPurchaseRequestDTO;
import com.apiproject.DTOs.General.ShPurchaseResponseDTO;
import com.apiproject.exceptions.PurchaseBusyException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Puerta de entrada de las compras (normal y segunda mano). Envuelve la compra en una transaccion con:
 * lock_timeout (no congelar la app), idempotencia opcional (Idempotency-Key) y traduccion de
 * bloqueos fallidos/deadlocks a PurchaseBusyException (503 + Retry-After). La logica de la compra
 * sigue en SaleService / ShSaleService, que se unen a esta misma transaccion.
 */
@Service
@RequiredArgsConstructor
public class PurchaseGuardService {

    static final String SCOPE_SALE = "SALE_PURCHASE";
    static final String SCOPE_SH_SALE = "SH_SALE_PURCHASE";

    private final SaleService saleService;
    private final ShSaleService shSaleService;
    private final IdempotencyService idempotencyService;
    private final PurchaseLockTimeout purchaseLockTimeout;

    @Value("${app.purchase.retry-after-seconds:3}")
    private int retryAfterSeconds;

    @Transactional
    public PurchaseResponseDTO purchase(PurchaseRequestDTO request, Long clientId, String idempotencyKey) {
        return guarded(SCOPE_SALE, clientId, idempotencyKey, request, PurchaseResponseDTO.class,
                () -> saleService.purchase(request, clientId));
    }

    @Transactional
    public ShPurchaseResponseDTO purchaseSecondHand(ShPurchaseRequestDTO request, Long clientId, String idempotencyKey) {
        return guarded(SCOPE_SH_SALE, clientId, idempotencyKey, request, ShPurchaseResponseDTO.class,
                () -> shSaleService.purchase(request, clientId));
    }

    private <T> T guarded(String scope, Long clientId, String idempotencyKey, Object request,
                          Class<T> responseType, Supplier<T> purchase) {
        try {
            purchaseLockTimeout.apply();

            if (idempotencyKey == null) {
                return purchase.get();
            }

            Optional<T> previous = idempotencyService.claimOrReplay(clientId, scope, idempotencyKey, request, responseType);
            if (previous.isPresent()) {
                return previous.get();
            }

            T response = purchase.get();
            idempotencyService.storeResponse(clientId, scope, idempotencyKey, response);
            return response;
        } catch (PessimisticLockingFailureException e) {
            // lock_timeout (55P03) o deadlock (40P01): la transaccion se revierte entera y el cliente reintenta.
            throw new PurchaseBusyException(retryAfterSeconds, e);
        }
    }
}
