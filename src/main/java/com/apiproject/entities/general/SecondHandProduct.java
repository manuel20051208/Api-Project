package com.apiproject.entities.general;

import java.math.BigDecimal;

import com.apiproject.entities.admin.SecondHandProductImage;
import com.apiproject.entities.admin.UserAdmin;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Guardamos el producto de segunda mano con su estado de uso, stock e imagenes. */
@Data
@DynamicUpdate
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "secondhand_product")
public class SecondHandProduct {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, name = "name")
    private String name;

    @Column(nullable = false, name = "price", precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false, name = "stock")
    private Integer stock;

    @Column(nullable = false)
    private String category;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active = true;

    @Column(name = "time_of_use", nullable = false)
    private LocalDateTime timeOfUse;

    @Column(name = "level_of_secondhand_product", nullable = false)
    private Long levelOfSecondHandProduct;

    @BatchSize(size = 50)
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC")
    @JsonIgnore
    private List<SecondHandProductImage> images = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_users", nullable = false)
    @JsonIgnore
    private UserAdmin userAdmin;
}
