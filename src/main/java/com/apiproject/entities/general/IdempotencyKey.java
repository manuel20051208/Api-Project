package com.apiproject.entities.general;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Llave de idempotencia de una compra: guarda el hash del carrito y la respuesta que se devolvio,
 * para que un reintento (doble clic, red caida) reciba la misma compra en vez de crear otra.
 * Se inserta en la misma transaccion de la compra: si la compra falla, la llave tampoco queda.
 */
@Data
@NoArgsConstructor
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false)
    private Long clientId;

    @Column(nullable = false, length = 40)
    private String scope;

    @Column(name = "idem_key", nullable = false, length = 100)
    private String idemKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_body")
    private String responseBody;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
