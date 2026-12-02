package com.apiproject.controllers;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Paginacion opcional: sin page/size responde el array de siempre; con page/size un Page.
 * Y el catalogo publico (normal y segunda mano) solo trae productos activos con imagen.
 */
@SpringBootTest
@Transactional
class OptionalPagingTest {

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private MockMvc mvc;
    private long adminId;

    @BeforeEach
    void seed() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
        adminId = jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name) "
                + "VALUES ('Admin', 'paging@test.local', 'x', 'Tienda Paging') RETURNING id", Long.class);
    }

    private JsonNode getJson(String url) throws Exception {
        MvcResult r = mvc.perform(get(url)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), url + " -> " + r.getResponse().getContentAsString());
        return objectMapper.readTree(r.getResponse().getContentAsString());
    }

    private void product(String name, boolean active, boolean withImage) {
        long id = jdbc.queryForObject("INSERT INTO products (name, price, stock, category, active, id_users) "
                + "VALUES (?, 10, 5, 'CategoriaPaging', ?, ?) RETURNING id", Long.class, name, active, adminId);
        if (withImage) {
            jdbc.update("INSERT INTO product_image (url, display_order, product_id, user_id) VALUES ('http://img', 1, ?, ?)", id, adminId);
        }
    }

    @Test
    void serviciosDeUnaTienda_arraySinParametros_pageConParametros() throws Exception {
        for (int i = 1; i <= 3; i++) {
            jdbc.update("INSERT INTO services_offered (user_id, name_of_service, value_of_service, description_of_service) "
                    + "VALUES (?, ?, 10, 'd')", adminId, "Servicio " + i);
        }

        JsonNode all = getJson("/api/services/catalog/" + adminId);
        assertTrue(all.isArray());
        assertEquals(3, all.size());

        JsonNode page = getJson("/api/services/catalog/" + adminId + "?page=1&size=2");
        assertEquals(1, page.get("content").size());
        assertEquals(3, page.get("page").get("totalElements").asInt());
        assertEquals(2, page.get("page").get("totalPages").asInt());

        assertEquals(400, mvc.perform(get("/api/services/catalog/" + adminId + "?size=0")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/services/catalog/" + adminId + "?page=-1")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/services/catalog/" + adminId + "?size=101")).andReturn().getResponse().getStatus());
    }

    @Test
    void categoria_soloActivosConImagen_yPaginada() throws Exception {
        product("A con imagen", true, true);
        product("B con imagen", true, true);
        product("C con imagen", true, true);
        product("D sin imagen", true, false);
        product("E inactivo", false, true);

        JsonNode all = getJson("/api/product/search/category/categoriapaging");
        assertEquals(3, all.size());

        JsonNode page = getJson("/api/product/search/category/CategoriaPaging?page=0&size=2");
        assertEquals(3, page.get("page").get("totalElements").asInt());
        assertEquals("A con imagen", page.get("content").get(0).get("name").asString());
        assertEquals(1, page.get("content").get(0).get("images").size());
    }

    @Test
    void segundaMano_catalogoPublicoSoloConImagen() throws Exception {
        long conImagen = jdbc.queryForObject("INSERT INTO secondhand_product (name, price, stock, category, active, time_of_use, "
                + "level_of_secondhand_product, id_users) VALUES ('ShPaging con', 10, 1, 'x', TRUE, now(), 1, ?) RETURNING id", Long.class, adminId);
        jdbc.update("INSERT INTO secondhand_product_images (url, display_order, product_id) VALUES ('http://img', 1, ?)", conImagen);
        jdbc.update("INSERT INTO secondhand_product (name, price, stock, category, active, time_of_use, "
                + "level_of_secondhand_product, id_users) VALUES ('ShPaging sin', 10, 1, 'x', TRUE, now(), 1, ?)", adminId);

        JsonNode all = getJson("/api/sh-product/search/active?search=ShPaging");
        assertEquals(1, all.size());
        assertEquals("ShPaging con", all.get(0).get("name").asString());

        JsonNode page = getJson("/api/sh-product/search/active?search=ShPaging&size=5");
        assertEquals(1, page.get("page").get("totalElements").asInt());
    }
}
