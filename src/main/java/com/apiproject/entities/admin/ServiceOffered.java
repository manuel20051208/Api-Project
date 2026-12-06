package com.apiproject.entities.admin;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.apiproject.entities.admin.UserAdmin;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

/** Guardamos los servicios que ofrece una tienda o profesional, con precio y unidad de cobro. */
@Data
@DynamicUpdate
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "services_offered")
public class ServiceOffered {
    /** Unidad del precio (V29): el catalogo de servicios es tambien el del perfil profesional del admin. */
    public static final String UNIT_HOUR = "HOUR";
    public static final String UNIT_JOB = "JOB";
    public static final String UNIT_VISIT = "VISIT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name_of_service", length = 80, nullable = false)
    private String nameOfService;

    @Column(name = "value_of_service", nullable = false, precision = 12, scale = 2)
    private BigDecimal valueOfService;

    @Column(name = "description_of_service", length = 500)
    private String descriptionOfService;

    /** HOUR | JOB | VISIT */
    @Column(name = "price_unit", length = 8, nullable = false)
    private String priceUnit = UNIT_JOB;

    /** false = dado de baja (no sale en el catalogo ni en el perfil profesional; las contrataciones lo conservan). */
    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    @JsonIgnore
    private UserAdmin userAdmin;
}
