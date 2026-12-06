package com.apiproject.controllers;

import com.apiproject.security.JwtService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Crear y editar productos de segunda mano con ShProductRequestDTO (POST /saveShProduct, PUT /update/{id}),
 * con campos extra (userAdmin, active) que se ignoran.
 */
@SpringBootTest
@Transactional
class ShProductRequestFlowTest {

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwtService;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private EntityManager entityManager;

    private MockMvc mvc;
    private long adminId;
    private String token;

    @BeforeEach
    void seed() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
        adminId = jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name, email_verified) "
                + "VALUES ('Admin', 'sh-product-dto@test.local', 'x', 'Tienda SH DTO', TRUE) RETURNING id", Long.class);
        token = "Bearer " + jwtService.generateAdminToken(adminId, "sh-product-dto@test.local", "ADMIN");
    }

    private JsonNode send(MockHttpServletRequestBuilder request,
                          String body, int expectedStatus) throws Exception {
        var result = mvc.perform(request.header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
        assertEquals(expectedStatus, result.getStatus(), result.getContentAsString());
        return result.getContentAsString().isEmpty() ? null : jsonMapper.readTree(result.getContentAsString());
    }

    @Test
    void crearYEditarConElJsonDelInventario() throws Exception {
        JsonNode created = send(post("/api/sh-product/saveShProduct"), """
                {"name":"Camisa","price":20,"stock":10,"category":"Ropa","description":null,"timeOfUse":"2025-06-01T00:00:00","levelOfSecondHandProduct":3,"active":false,
                 "userAdmin":{"id":999999}}
                """, 200);

        long id = created.get("id").asLong();
        assertTrue(id > 0);
        assertTrue(created.get("active").asBoolean(), "nace activo aunque el body mande active=false");
        assertEquals(3, created.get("levelOfSecondHandProduct").asInt());
        assertEquals(adminId, created.get("userAdminId").asLong(), "el dueño sale del token, no del body");
        assertEquals(0, created.get("price").decimalValue().compareTo(new BigDecimal("20.00")));

        JsonNode updated = send(put("/api/sh-product/update/" + id), """
                {"name":"Camisa azul","price":25.5,"stock":7,"category":"Ropa","description":"Talla M","levelOfSecondHandProduct":4,
                 "userAdmin":{"id":999999}}
                """, 200);

        assertEquals("Camisa azul", updated.get("name").asText());
        assertEquals(7, updated.get("stock").asInt());
        assertEquals("Talla M", updated.get("description").asText());
        assertEquals(4, updated.get("levelOfSecondHandProduct").asInt());
        assertTrue(updated.get("timeOfUse").asText().startsWith("2025-06-01"), "timeOfUse ausente en update = se conserva");

        entityManager.flush(); // el test es @Transactional: bajar a la BD antes de leer con JDBC
        Map<String, Object> row = jdbc.queryForMap("SELECT name, stock, active, id_users FROM secondhand_product WHERE id = ?", id);
        assertEquals("Camisa azul", row.get("name"));
        assertEquals(true, row.get("active"));
        assertEquals(adminId, ((Number) row.get("id_users")).longValue());
    }

    @Test
    void editarSoloElStockDejaLoDemas() throws Exception {
        long id = send(post("/api/sh-product/saveShProduct"),
                "{\"name\":\"Gorra\",\"price\":15,\"stock\":3,\"category\":\"Accesorios\",\"timeOfUse\":\"2025-01-01T00:00:00\",\"levelOfSecondHandProduct\":2}", 200).get("id").asLong();

        JsonNode updated = send(put("/api/sh-product/update/" + id), "{\"stock\":9}", 200);

        assertEquals("Gorra", updated.get("name").asText());
        assertEquals(9, updated.get("stock").asInt());
        assertEquals("Accesorios", updated.get("category").asText());
    }

    @Test
    void crearSinPrecioEs400() throws Exception {
        send(post("/api/sh-product/saveShProduct"), "{\"name\":\"X\",\"stock\":1,\"category\":\"Y\",\"timeOfUse\":\"2025-01-01T00:00:00\",\"levelOfSecondHandProduct\":2}", 400);
    }
}
