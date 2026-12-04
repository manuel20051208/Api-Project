package com.apiproject.entities.professional;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Resena verificada: solo de una contratacion COMPLETED, una por contratacion, la hace quien contrato. */
@Entity
@Table(name = "service_hire_reviews")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ServiceHireReview {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hire_id", nullable = false, updatable = false)
    private Long hireId;

    @Column(name = "profile_id", nullable = false, updatable = false)
    private Long profileId;

    @Column(name = "client_id", nullable = false, updatable = false)
    private Long clientId;

    /** 1..5 */
    @Column(nullable = false)
    private Short rating;

    @Column(length = 1000)
    private String comment;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
