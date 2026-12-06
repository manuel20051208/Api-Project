package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.enums.HireStatus;
import com.apiproject.services.admin.ServiceCuponService;
import com.apiproject.services.professional.ServiceHireService.Party;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Canje de cupones de servicio en contrataciones reales. */
@SpringBootTest
@Transactional
class HireCouponFlowTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfessionalProfileService profiles;
    @Autowired ServiceHireService hires;
    @Autowired ServiceCuponService cupons;
    long professional, otherAdmin, client, outsider, profileId, serviceId;

    @BeforeEach
    void seed() {
        professional = admin("Profesional");
        otherAdmin = admin("Otro");
        client = client("Cliente");
        outsider = client("Ajeno");
        profileId = profiles.upsert(professional, new ProfessionalProfileRequestDTO(null, "Aire", null, "Hogar",
                List.of("Aire"), 5, null, null, null, null, null, null)).profile().id();
        serviceId = profiles.createOffering(professional,
                new ProfessionalOfferingRequestDTO("Mantenimiento", null, new BigDecimal("100"), "VISIT")).id();
    }

    private long admin(String name) {
        String email = UUID.randomUUID() + "@test.local";
        return jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,email_verified,business_name,phone,latitude,longitude,store_address)
                VALUES (?,?,?,?,?,3001234567,10,-74,'Calle 1') RETURNING id
                """, Long.class, name, email, "x", true, name);
    }

    private long client(String name) {
        String email = UUID.randomUUID() + "@test.local";
        return jdbc.queryForObject("INSERT INTO clients (full_name,email,username,password,email_verified) VALUES (?,?,?,?,?) RETURNING id",
                Long.class, name, email, email, "x", true);
    }

    private long coupon(String code, long owner, int quantity, LocalDateTime expires) {
        return jdbc.queryForObject("""
                INSERT INTO services_cupon (service_cupon_code,cupon_date_limit,discount,quantity,user_id,applies_to_all)
                VALUES (?,?,10,?,?,false) RETURNING id
                """, Long.class, code, Timestamp.valueOf(expires), quantity, owner);
    }

    private HireRequestDTO request(String code) {
        return new HireRequestDTO(serviceId, "Reparar aire", null, null, null, null, code);
    }

    private int quantity(long couponId) {
        return jdbc.queryForObject("SELECT quantity FROM services_cupon WHERE id=?", Integer.class, couponId);
    }

    private long usages(long couponId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM services_cupons_used_by_clients WHERE service_cupon_id=?", Long.class, couponId);
    }

    private void status(int expected, Executable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action).getStatusCode().value());
    }

    @Test
    void publicoDescuentaYNoSeUsaDosVeces() {
        long couponId = coupon("PUBLICO", professional, 3, LocalDateTime.now().plusDays(2));
        HireDTO created = hires.create(client, profileId, request("PUBLICO"));
        assertEquals("PUBLICO", created.cuponCode());
        assertEquals(0, new BigDecimal("10").compareTo(created.discountPercent()));
        assertEquals(2, quantity(couponId));
        assertEquals(1, usages(couponId));
        assertEquals(created.id(), jdbc.queryForObject("SELECT hire_id FROM services_cupons_used_by_clients WHERE service_cupon_id=?", Long.class, couponId));
        HireDTO accepted = hires.decide(professional, created.id(), HireStatus.ACCEPTED,
                new HireDecisionDTO(new BigDecimal("100"), null));
        assertEquals(new BigDecimal("90.00"), accepted.finalPrice());
        status(409, () -> hires.create(client, profileId, request("PUBLICO")));
    }

    @Test
    void exclusivoCuentaElUsoYExigeAsignacion() {
        long couponId = coupon("EXCLUSIVO", professional, 3, LocalDateTime.now().plusDays(2));
        jdbc.update("INSERT INTO service_cupon_to_a_client (client_id,service_cupon_id,service_id,usage_limit) VALUES (?,?,?,2)",
                client, couponId, serviceId);
        status(403, () -> hires.create(outsider, profileId, request("EXCLUSIVO")));
        hires.create(client, profileId, request("EXCLUSIVO"));
        assertEquals(1L, cupons.findAssignmentsWithUsageByCupon(professional, couponId).getFirst().usedCount());
    }

    @Test
    void rechazoYCancelacionDevuelvenElUso() {
        long couponId = coupon("DEVOLVER", professional, 3, LocalDateTime.now().plusDays(2));
        long rejected = hires.create(client, profileId, request("DEVOLVER")).id();
        hires.decide(professional, rejected, HireStatus.REJECTED, null);
        assertEquals(3, quantity(couponId));
        assertEquals(0, usages(couponId));
        long cancelled = hires.create(client, profileId, request("DEVOLVER")).id();
        hires.decide(professional, cancelled, HireStatus.ACCEPTED, new HireDecisionDTO(new BigDecimal("100"), null));
        hires.cancel(Party.client(client), cancelled, null);
        assertEquals(3, quantity(couponId));
        assertEquals(0, usages(couponId));
    }

    @Test
    void expiradoYAjenoSeRechazan() {
        coupon("EXPIRADO", professional, 2, LocalDateTime.now().minusDays(1));
        coupon("AJENO", otherAdmin, 2, LocalDateTime.now().plusDays(1));
        long futuro = coupon("FUTURO", professional, 2, LocalDateTime.now().plusDays(1));
        jdbc.update("UPDATE services_cupon SET start_date=? WHERE id=?", Timestamp.valueOf(LocalDateTime.now().plusHours(1)), futuro);
        status(409, () -> hires.create(client, profileId, request("EXPIRADO")));
        status(409, () -> hires.create(client, profileId, request("AJENO")));
        status(409, () -> hires.create(client, profileId, request("FUTURO")));
    }

    @Test
    void validateDelClienteAplicaSusReglas() {
        coupon("VALIDA", professional, 3, LocalDateTime.now().plusDays(2));
        assertTrue(cupons.validateForOwner("VALIDA", professional, client, null).valid());
        hires.create(client, profileId, request("VALIDA"));
        var usado = cupons.validateForOwner("VALIDA", professional, client, null);
        assertFalse(usado.valid());
        assertEquals("Ya usaste este cupon", usado.message());
        // sin cliente (admin/publico) solo mira vigencia y usos
        assertTrue(cupons.validateForOwner("VALIDA", professional).valid());

        long exclusivo = coupon("SOLOUNO", professional, 3, LocalDateTime.now().plusDays(2));
        jdbc.update("INSERT INTO service_cupon_to_a_client (client_id,service_cupon_id,service_id,usage_limit) VALUES (?,?,?,1)",
                client, exclusivo, serviceId);
        assertFalse(cupons.validateForOwner("SOLOUNO", professional, outsider, null).valid());
        assertTrue(cupons.validateForOwner("SOLOUNO", professional, client, serviceId).valid());
    }
}
