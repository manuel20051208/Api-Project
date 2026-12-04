package com.apiproject.entities.professional;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Perfil de un profesional independiente (V27): una persona (cuenta CLIENT) que ofrece sus servicios
 * y puede ser contratada por otros clientes. Uno por cliente (uk_professional_profiles_client).
 */
@Entity
@DynamicUpdate
@Table(name = "professional_profiles")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProfessionalProfile {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false, updatable = false)
    private Long clientId;

    @Column(name = "display_name", nullable = false, length = 80)
    private String displayName;

    /** Frase corta: "Tecnico en aires acondicionados y refrigeracion". */
    @Column(nullable = false, length = 120)
    private String headline;

    @Column(length = 1000)
    private String bio;

    /** Rubro libre en mayusculas: ELECTRICIDAD, REFRIGERACION, PLOMERIA... */
    @Column(nullable = false, length = 40)
    private String category;

    /** Habilidades separadas por coma. */
    @Column(length = 500)
    private String skills;

    @Column(name = "years_experience")
    private Short yearsExperience;

    @Column(name = "hourly_rate", precision = 12, scale = 2)
    private BigDecimal hourlyRate;

    @Column(length = 500)
    private String photo;

    @Column(length = 20)
    private String phone;

    @Column(length = 255)
    private String address;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal longitude;

    /** Hasta donde se desplaza a trabajar. */
    @Column(name = "service_radius_km", nullable = false, precision = 5, scale = 1)
    private BigDecimal serviceRadiusKm;

    /** Acepta trabajos nuevos ahora mismo (sigue visible aunque sea false). */
    @Column(nullable = false)
    private boolean available = true;

    /** false = perfil dado de baja (no aparece en busquedas ni se puede contratar). */
    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
