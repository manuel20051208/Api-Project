package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.config.CacheConstants;
import com.apiproject.enums.HireStatus;
import com.apiproject.security.JwtService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.CacheManager;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@Transactional
class ProfessionalFlowTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfessionalProfileService profiles;
    @Autowired ServiceHireService hires;
    @Autowired ProfessionalTrustService trust;
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    @Autowired JwtService jwt;
    @Autowired CacheManager cacheManager;
    long professional;
    long client;
    long outsider;
    long profileId;

    @BeforeEach
    void seed() {
        cacheManager.getCache(CacheConstants.PROFESSIONAL_PLATFORM_STATS).clear();
        professional = client("Profesional", true);
        client = client("Cliente", false);
        outsider = client("Ajeno", false);
        profileId = profiles.upsert(professional, profileRequest()).profile().id();
    }

    private long client(String name, boolean verified) {
        String email = UUID.randomUUID() + "@test.local";
        return jdbc.queryForObject("INSERT INTO clients (full_name,email,username,password,email_verified) VALUES (?,?,?,?,?) RETURNING id",
                Long.class, name, email, email, "x", verified);
    }

    private ProfessionalProfileRequestDTO profileRequest() {
        return new ProfessionalProfileRequestDTO(" Técnico ", " Aire ", null, " refrigeracion ",
                List.of(" Aire ", "aire", " Frío "), 5, null, null, "3001234567", null,
                new BigDecimal("10"), new BigDecimal("-74"), null, null);
    }

    private HireRequestDTO hireRequest() {
        return new HireRequestDTO(null, "Reparar aire", null, null, null, null);
    }

    @Test
    void upsertNormalizaYReactiva() {
        ProfessionalProfileDTO first = profiles.mine(professional);
        assertEquals("REFRIGERACION", first.category());
        assertEquals(List.of("Aire", "Frío"), first.skills());
        assertEquals(0, first.serviceRadiusKm().compareTo(BigDecimal.TEN));
        assertTrue(first.available());
        profiles.deactivate(professional);
        assertFalse(profiles.mine(professional).active());
        assertFalse(profiles.upsert(professional, profileRequest()).created());
        assertTrue(profiles.mine(professional).active());
    }

    @Test
    void flujoYTransicionesInvalidas() {
        HireDTO pending = hires.create(client, profileId, hireRequest());
        assertEquals("PENDING", pending.status());
        conflict(() -> hires.complete(professional, pending.id()));
        notFound(() -> hires.get(outsider, pending.id()));
        notFound(() -> hires.decide(client, pending.id(), HireStatus.ACCEPTED, null));
        conflict(() -> hires.review(client, pending.id(), new HireReviewRequestDTO(5, "Bien")));
        assertEquals("ACCEPTED", hires.decide(professional, pending.id(), HireStatus.ACCEPTED,
                new HireDecisionDTO(new BigDecimal("90000"), "Listo")).status());
        conflict(() -> hires.decide(professional, pending.id(), HireStatus.REJECTED, null));
        assertEquals("COMPLETED", hires.complete(professional, pending.id()).status());
        conflict(() -> hires.complete(professional, pending.id()));
        conflict(() -> hires.cancel(client, pending.id(), null));
        assertEquals(5, hires.review(client, pending.id(), new HireReviewRequestDTO(5, "Bien")).rating());
        conflict(() -> hires.review(client, pending.id(), new HireReviewRequestDTO(4, "Otra")));
        notFound(() -> hires.review(outsider, pending.id(), new HireReviewRequestDTO(5, null)));

        HireDTO rejected = hires.create(client, profileId, hireRequest());
        hires.decide(professional, rejected.id(), HireStatus.REJECTED, null);
        conflict(() -> hires.complete(professional, rejected.id()));
        conflict(() -> hires.cancel(client, rejected.id(), null));
        HireDTO cancelled = hires.create(client, profileId, hireRequest());
        hires.cancel(client, cancelled.id(), null);
        conflict(() -> hires.decide(professional, cancelled.id(), HireStatus.ACCEPTED, null));
        conflict(() -> hires.cancel(client, cancelled.id(), null));
        badRequest(() -> hires.create(professional, profileId, hireRequest()));
    }

    @Test
    void confianzaSobreDatosConocidos() {
        for (int rating : new int[]{5,5,4,3}) {
            long h = hires.create(client, profileId, hireRequest()).id();
            hires.decide(professional, h, HireStatus.ACCEPTED, null);
            hires.complete(professional, h);
            hires.review(client, h, new HireReviewRequestDTO(rating, null));
        }
        long rejected = hires.create(client, profileId, hireRequest()).id();
        hires.decide(professional, rejected, HireStatus.REJECTED, null);
        long cancelled = hires.create(client, profileId, hireRequest()).id();
        hires.cancel(client, cancelled, null);
        ProfessionalTrustDTO stats = trust.forProfile(profileId);
        assertEquals(4.25, stats.ratingAverage());
        assertEquals(2L, stats.ratingDistribution().get(5));
        assertEquals(1L, stats.ratingDistribution().get(4));
        assertEquals(1L, stats.ratingDistribution().get(3));
        assertEquals(4, stats.completedJobs());
        assertEquals(6, stats.totalHires());
        assertEquals(1, stats.uniqueClients());
        assertEquals(1, stats.repeatClients());
        assertEquals(0.8, stats.acceptanceRate());
        assertEquals(1.0, stats.completionRate());
        assertEquals(0.17, stats.cancellationRate());
        assertTrue(stats.badges().contains("VERIFIED_EMAIL"));
        assertTrue(stats.badges().contains("EXPERIENCED"));
        assertEquals(75, stats.trustScore());
        PlatformTrustStatsDTO platform = trust.platform();
        assertTrue(platform.activeProfessionals() >= 1);
        assertTrue(platform.completedJobs() >= 4);
        assertTrue(platform.topCategories().stream().anyMatch(c -> c.category().equals("REFRIGERACION")));
    }

    @Test
    void seguridadYAccesoPublico() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        String clientToken = jwt.generateClientToken(client, "client@test.local", "CLIENT");
        String adminToken = jwt.generateAdminToken(99999L, "admin@test.local", "ADMIN");
        assertEquals(200, mvc.perform(get("/api/professionals/" + profileId)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/professionals/stats")).andReturn().getResponse().getStatus());
        assertEquals(401, mvc.perform(get("/api/hires/my")).andReturn().getResponse().getStatus());
        assertEquals(403, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + clientToken)).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/hires/my").header("Authorization", "Bearer " + clientToken).param("status", "WHAT")).andReturn().getResponse().getStatus());
    }

    private void conflict(org.junit.jupiter.api.function.Executable action) { assertEquals(409, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
    private void notFound(org.junit.jupiter.api.function.Executable action) { assertEquals(404, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
    private void badRequest(org.junit.jupiter.api.function.Executable action) { assertEquals(400, assertThrows(ResponseStatusException.class, action).getStatusCode().value()); }
}
