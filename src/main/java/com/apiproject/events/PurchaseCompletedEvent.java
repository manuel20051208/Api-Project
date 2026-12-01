package com.apiproject.events;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Se publica al final de una compra (normal o de segunda mano). Los listeners que escriben
 * (notificaciones) lo procesan solo si la compra hizo commit.
 *
 * @param purchasedAt created_at de las ventas de esta compra (sirve para saber si el cliente
 *                    ya habia comprado antes en la tienda)
 */
public record PurchaseCompletedEvent(
        Long clientId,
        String clientName,
        boolean secondHand,
        LocalDateTime purchasedAt,
        List<Line> lines
) {
    /** Un producto vendido: a que tienda, cuanto se cobro y como quedo el stock. */
    public record Line(
            Long adminId,
            Long productId,
            String productName,
            int quantity,
            int stockAfter,
            BigDecimal chargedAmount
    ) {
    }
}
