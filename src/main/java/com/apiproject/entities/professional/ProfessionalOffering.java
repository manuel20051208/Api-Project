package com.apiproject.entities.professional;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Un servicio concreto que ofrece un profesional (tabla professional_services). */
@Entity
@DynamicUpdate
@Table(name = "professional_services")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProfessionalOffering {
    public static final String UNIT_HOUR = "HOUR";
    public static final String UNIT_JOB = "JOB";
    public static final String UNIT_VISIT = "VISIT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "profile_id", nullable = false, updatable = false)
    private Long profileId;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(length = 500)
    private String description;

    @Column(name = "price_from", precision = 12, scale = 2)
    private BigDecimal priceFrom;

    /** HOUR, JOB o VISIT. */
    @Column(name = "price_unit", nullable = false, length = 8)
    private String priceUnit = UNIT_JOB;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
