package com.apiproject.entities.client;

import com.apiproject.enums.ColorTypes;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Guardamos la cuenta del comprador y sus datos de contacto y tarjetas. */
@Entity
@DynamicUpdate
@Table(name = "clients")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UserClient {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name")
    private String fullName;

    @Column(name = "email")
    private String email;

    @Column(name = "password")
    private String password;

    /** V20: sin verificar no puede iniciar sesion (las cuentas viejas quedaron verificadas). */
    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "phone")
    private Long phone;

    @OneToMany(mappedBy = "userClient", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PaymentCard> paymentCards = new ArrayList<>();

    @Column(name = "address")
    private String address;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "photo")
    private String photo;

    @Column(name = "color_config")
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Enumerated(EnumType.STRING)
    private ColorTypes colorTypes;
}
