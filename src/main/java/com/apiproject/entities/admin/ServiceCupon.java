package com.apiproject.entities.admin;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

/** Guardamos el cupon de servicios con su descuento, vigencia y usos disponibles. */
@Data
@DynamicUpdate
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "services_cupon")
public class ServiceCupon {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // En el DBML la columna venia como sh_cupon_code; se normalizo a service_cupon_code
    @Column(name = "service_cupon_code", length = 15, nullable = false)
    private String serviceCuponCode;

    @Column(name = "cupon_date_limit", nullable = false)
    private LocalDateTime cuponDateLimit;

    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal discount;

    private Integer quantity;

    /** Desde cuando vale. null = desde que se creo (cupones anteriores a V26). */
    @Column(name = "start_date")
    private LocalDateTime startDate;

    /** true = aplica a toda la tienda (cupon basico), sin enlaces por producto/servicio. */
    @Column(name = "applies_to_all", nullable = false)
    private boolean appliesToAll;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    @JsonIgnore
    private UserAdmin userAdmin;
}
