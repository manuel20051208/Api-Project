package com.apiproject.entities.client;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Notificacion para un cliente (compra confirmada, cupon asignado, venta cancelada por la tienda). */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Entity
@Table(name = "client_notifications")
public class ClientNotification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false)
    private Long clientId;

    /** COMPRA_CONFIRMADA | CUPON_ASIGNADO | VENTA_CANCELADA */
    @Column(nullable = false, length = 20)
    private String type;

    @Column(nullable = false, length = 500)
    private String message;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;
}
