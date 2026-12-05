package com.apiproject.entities.professional;

import com.apiproject.enums.HireStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Un cliente contrata a un profesional. Flujo: PENDING -> ACCEPTED | REJECTED (profesional);
 * ACCEPTED -> COMPLETED (profesional); PENDING/ACCEPTED -> CANCELLED (cualquiera, guarda cancelledBy).
 */
@Entity
@DynamicUpdate
@Table(name = "service_hires")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ServiceHire {
    public static final String BY_CLIENT = "CLIENT";
    public static final String BY_PROFESSIONAL = "PROFESSIONAL";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "profile_id", nullable = false, updatable = false)
    private Long profileId;

    /** Cliente que contrata. */
    @Column(name = "client_id", nullable = false, updatable = false)
    private Long clientId;

    @Column(name = "professional_service_id")
    private Long professionalServiceId;

    @Column(nullable = false, length = 1000)
    private String description;

    @Column(length = 255)
    private String address;

    @Column(precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "scheduled_for")
    private LocalDateTime scheduledFor;

    @Column(name = "agreed_price", precision = 12, scale = 2)
    private BigDecimal agreedPrice;

    /** V31: cupon de servicio canjeado al crear (se devuelve si se rechaza o cancela). */
    @Column(name = "service_cupon_id")
    private Long serviceCuponId;

    /** V31: % de descuento del cupon, congelado al crear; se aplica sobre agreedPrice. */
    @Column(name = "discount_percent", precision = 5, scale = 2)
    private BigDecimal discountPercent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private HireStatus status = HireStatus.PENDING;

    @Column(name = "cancelled_by", length = 12)
    private String cancelledBy;

    @Column(name = "response_note", length = 500)
    private String responseNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
}
