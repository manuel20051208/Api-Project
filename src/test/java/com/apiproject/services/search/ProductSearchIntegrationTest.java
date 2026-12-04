package com.apiproject.services.search;

import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.DTOs.Search.ProductSearchResponseDTO;
import com.apiproject.services.search.embedding.EmbeddingClient;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Busqueda de productos contra Postgres real. La parte de texto corre siempre; la semantica solo si
 * la base tiene pgvector (en CI: imagen pgvector/pgvector). El proveedor de embeddings es un falso
 * determinista: palabras del mismo "tema" caen en la misma dimension, asi "tenis para correr"
 * queda cerca de "zapatillas running" sin compartir palabras.
 */
@SpringBootTest
class ProductSearchIntegrationTest {

    private static final String EMAIL = "search-flow@test.local";
    private static final int DIM = 768;
    private static final Map<String, Integer> TOPICS = Map.ofEntries(
            Map.entry("zapatillas", 0), Map.entry("tenis", 0), Map.entry("correr", 0), Map.entry("running", 0),
            Map.entry("deportivo", 0), Map.entry("trotar", 0),
            Map.entry("licuadora", 1), Map.entry("cocina", 1), Map.entry("batidos", 1), Map.entry("hogar", 1),
            Map.entry("taladro", 2), Map.entry("herramienta", 2), Map.entry("construccion", 2));

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ProductSearchService searchService;
    @Autowired private ProductSearchEngine engine;
    @Autowired private ProductEmbeddingIndexer indexer;
    @Autowired private VectorStoreStatus vectorStoreStatus;
    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @MockitoBean private EmbeddingClient embeddingClient;

    private long adminId;
    private long otherAdminId;
    private long zapatillasId;
    private long licuadoraId;
    private long inactivoId;
    private long shTaladroId;

    /** Vector falso: 1.0 en la dimension del tema de cada palabra conocida, 0.05 en una dimension por hash del resto. */
    static float[] fakeEmbedding(String text) {
        float[] v = new float[DIM];
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (w.isBlank()) {
                continue;
            }
            Integer topic = TOPICS.get(w);
            if (topic != null) {
                v[topic] += 1f;
            } else {
                v[10 + Math.floorMod(w.hashCode(), DIM - 10)] += 0.05f;
            }
        }
        double n = 0;
        for (float x : v) {
            n += x * x;
        }
        n = Math.sqrt(n);
        for (int i = 0; i < DIM; i++) {
            v[i] = (float) (v[i] / n);
        }
        return v;
    }

    @BeforeEach
    void setUp() {
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("fake-768");
        when(embeddingClient.dimensions()).thenReturn(DIM);
        when(embeddingClient.embedQuery(anyString())).thenAnswer(inv -> fakeEmbedding(inv.getArgument(0)));
        when(embeddingClient.embedDocuments(anyList())).thenAnswer(inv ->
                ((List<String>) inv.getArgument(0)).stream().map(ProductSearchIntegrationTest::fakeEmbedding).toList());

        adminId = jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name) "
                + "VALUES ('Admin Search', ?, 'x', 'Tienda Search') RETURNING id", Long.class, EMAIL);
        otherAdminId = jdbc.queryForObject("INSERT INTO users (full_name, email, password, business_name) "
                + "VALUES ('Otro', ?, 'x', 'Otra Tienda') RETURNING id", Long.class, "other-" + EMAIL);
        zapatillasId = product(adminId, "Zapatillas running Aire", "Calzado", "Livianas, para trotar", true);
        licuadoraId = product(adminId, "Licuadora 600W", "Hogar", "Para batidos y cocina", true);
        inactivoId = product(adminId, "Zapatillas viejas", "Calzado", "Dadas de baja", false);
        product(otherAdminId, "Zapatillas de la otra tienda", "Calzado", "running", true);
        shTaladroId = jdbc.queryForObject("""
                INSERT INTO secondhand_product (name, price, stock, category, description, active, time_of_use,
                    level_of_secondhand_product, id_users)
                VALUES ('Taladro percutor usado', 50000, 1, 'Herramientas', 'Herramienta de construccion', TRUE, now(), 2, ?)
                RETURNING id""", Long.class, adminId);
        jdbc.update("INSERT INTO secondhand_product_images (url, display_order, product_id, user_id) VALUES ('http://img/t.jpg', 0, ?, ?)",
                shTaladroId, adminId);
        // SH sin imagen: el catalogo publico no lo muestra, la busqueda tampoco
        jdbc.queryForObject("""
                INSERT INTO secondhand_product (name, price, stock, category, description, active, time_of_use,
                    level_of_secondhand_product, id_users)
                VALUES ('Taladro sin foto', 1000, 1, 'Herramientas', 'x', TRUE, now(), 1, ?) RETURNING id""", Long.class, adminId);
    }

    private long product(long owner, String name, String category, String description, boolean active) {
        return jdbc.queryForObject("INSERT INTO products (name, price, stock, category, description, active, id_users) "
                + "VALUES (?, 99.90, 5, ?, ?, ?, ?) RETURNING id", Long.class, name, category, description, active, owner);
    }

    @AfterEach
    void cleanup() {
        if (vectorStoreStatus.refresh()) {
            jdbc.update("DELETE FROM product_embeddings WHERE (product_type = 'NEW' AND product_id IN "
                    + "(SELECT id FROM products WHERE id_users IN (?, ?))) OR (product_type = 'SECOND_HAND' AND product_id IN "
                    + "(SELECT id FROM secondhand_product WHERE id_users IN (?, ?)))", adminId, otherAdminId, adminId, otherAdminId);
        }
        jdbc.update("DELETE FROM secondhand_product_images WHERE user_id = ?", adminId);
        jdbc.update("DELETE FROM secondhand_product WHERE id_users IN (?, ?)", adminId, otherAdminId);
        jdbc.update("DELETE FROM products WHERE id_users IN (?, ?)", adminId, otherAdminId);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?)", adminId, otherAdminId);
    }

    private static Set<Long> ids(List<ProductSearchHitDTO> hits, String type) {
        return hits.stream().filter(h -> h.productType().equals(type)).map(ProductSearchHitDTO::productId)
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void texto_parcial_conErrorDeTipeo_soloActivos_ySinFotoNoSale() {
        List<ProductSearchHitDTO> hits = engine.search("zapatilas", Set.of(adminId), 10); // typo

        assertTrue(ids(hits, "NEW").contains(zapatillasId), hits.toString());
        assertFalse(ids(hits, "NEW").contains(inactivoId));

        List<ProductSearchHitDTO> sh = engine.search("taladro", Set.of(adminId), 10);
        assertEquals(Set.of(shTaladroId), ids(sh, "SECOND_HAND"));
        ProductSearchHitDTO card = sh.stream().filter(h -> h.productId() == shTaladroId).findFirst().orElseThrow();
        assertEquals("http://img/t.jpg", card.imageUrl());
        assertEquals("Tienda Search", card.businessName());
        assertEquals(adminId, card.adminId());

        // filtro por tienda: la otra tienda no aparece; lista vacia = nada
        assertTrue(engine.search("zapatillas", Set.of(adminId), 10).stream().allMatch(h -> h.adminId() == adminId));
        assertTrue(engine.search("zapatillas", Set.of(), 10).isEmpty());
        // comodines del usuario son texto
        assertTrue(engine.search("%%", Set.of(adminId), 10).isEmpty());
    }

    @Test
    void semantica_encuentraPorSignificado_sinPalabrasEnComun() {
        assumeTrue(vectorStoreStatus.refresh(), "la base no tiene pgvector: se prueba solo en CI");

        int embedded = indexer.run(adminId, Integer.MAX_VALUE);
        // el SH sin foto se indexa igual (no sale en la busqueda, pero queda listo cuando suba la foto); el inactivo no
        assertEquals(4, embedded);
        assertEquals(0, indexer.run(adminId, Integer.MAX_VALUE), "sin cambios no se vuelve a llamar al proveedor");

        List<ProductSearchHitDTO> hits = engine.search("tenis para correr", Set.of(adminId), 5);
        assertFalse(hits.isEmpty());
        assertEquals(zapatillasId, hits.getFirst().productId());
        // "tenis" tambien coincide por texto con la categoria Calzado (QueryExpansion): SEMANTIC o BOTH,
        // pero nunca solo TEXT, porque el nombre y la descripcion no comparten palabras con la consulta
        assertNotEquals("TEXT", hits.getFirst().matchedBy());
        assertFalse(ids(hits, "NEW").contains(licuadoraId), "la licuadora no se parece: queda bajo min-similarity");

        List<ProductSearchHitDTO> sh = engine.search("herramienta para construccion", Set.of(adminId), 5);
        assertEquals(shTaladroId, sh.getFirst().productId());

        // sin filtro de tiendas (indice HNSW) tambien la encuentra
        assertTrue(engine.search("tenis para correr", null, 50).stream()
                .anyMatch(h -> h.productId() == zapatillasId && "NEW".equals(h.productType())));

        // dar de baja borra su vector en el reindexado
        jdbc.update("UPDATE products SET active = FALSE WHERE id = ?", zapatillasId);
        indexer.reindex("NEW", zapatillasId);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product_embeddings WHERE product_type = 'NEW' AND product_id = ?",
                Integer.class, zapatillasId));
    }

    @Test
    void endpoint_publico_validaQ_yDiceElModo() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();

        assertEquals(400, mvc.perform(get("/api/search/products").param("q", "a")).andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(get("/api/search/products").param("q", "zapatillas").param("limit", "51"))
                .andReturn().getResponse().getStatus());
        assertEquals(200, mvc.perform(get("/api/search/products").param("q", "zapatillas"))
                .andReturn().getResponse().getStatus());
        int reindexSinSesion = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/search/reindex"))
                .andReturn().getResponse().getStatus();
        assertTrue(reindexSinSesion == 401 || reindexSinSesion == 403, "reindex es solo ADMIN: " + reindexSinSesion);

        ProductSearchResponseDTO res = searchService.search("  licuadora  ", null);
        assertEquals("licuadora", res.query());
        assertEquals(vectorStoreStatus.refresh() ? "HYBRID" : "TEXT", res.mode());
        assertTrue(res.results().stream().anyMatch(h -> h.productId() == licuadoraId));
    }

    @Test
    void cercaDeMi_tiendaConLoQueBusco_conTelefonoYProductos() throws Exception {
        // Barranquilla: la tienda a ~1 km, la otra a ~3 km; las dos venden "zapatillas"
        jdbc.update("UPDATE users SET latitude = 10.9878, longitude = -74.7889, store_address = 'Calle 1', phone = 3001112233 WHERE id = ?", adminId);
        jdbc.update("UPDATE users SET latitude = 11.0100, longitude = -74.8000, phone = NULL WHERE id = ?", otherAdminId);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();

        String body = mvc.perform(get("/api/search/nearby").param("q", "zapatillas")
                        .param("lat", "10.9800").param("lng", "-74.7889").param("radiusKm", "10"))
                .andReturn().getResponse().getContentAsString();
        tools.jackson.databind.JsonNode stores = tools.jackson.databind.json.JsonMapper.builder().build().readTree(body);

        assertTrue(stores.isArray() && stores.size() >= 2, body);
        tools.jackson.databind.JsonNode first = stores.get(0);
        assertEquals(adminId, first.get("adminId").asLong(), "la mas cercana con coincidencias gana");
        assertEquals("3001112233", first.get("phone").asString());
        assertTrue(first.get("matchedProducts").size() >= 1);
        assertEquals(zapatillasId, first.get("matchedProducts").get(0).get("productId").asLong());
        assertTrue(first.get("distanceKm").asDouble() < stores.get(1).get("distanceKm").asDouble());

        assertEquals(400, mvc.perform(get("/api/search/nearby").param("q", "z").param("lat", "10.98").param("lng", "-74.78"))
                .andReturn().getResponse().getStatus());
        assertEquals("[]", mvc.perform(get("/api/search/nearby").param("q", "algo que nadie vende xyz")
                .param("lat", "10.98").param("lng", "-74.78")).andReturn().getResponse().getContentAsString());
    }

    @Test
    void filtrosTipoCategoriaYExpansionDeTextoEnMapa() throws Exception {
        jdbc.update("UPDATE users SET latitude = 10.9800, longitude = -74.7889 WHERE id = ?", adminId);
        product(adminId, "Botas impermeables", "Calzado", "Para lluvia", true);
        product(adminId, "Sandalias", "Calzado", "Livianas", true);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();

        String body = mvc.perform(get("/api/search/nearby").param("q", "zapatos")
                .param("lat", "10.9800").param("lng", "-74.7889")
                .param("productType", "NEW").param("category", "calzado")
                .param("productsPerStore", "1")).andReturn().getResponse().getContentAsString();
        tools.jackson.databind.JsonNode stores = tools.jackson.databind.json.JsonMapper.builder().build().readTree(body);
        assertTrue(stores.size() >= 1, body);
        tools.jackson.databind.JsonNode first = stores.get(0);
        assertEquals(1, first.get("matchedProducts").size());
        assertTrue(first.get("totalMatches").asInt() >= 3, body);
        assertEquals("Calzado", first.get("matchedCategories").get(0).asString());
        assertTrue(engine.search("taladro", List.of(adminId), 10, "NEW", null).isEmpty());
        assertEquals(Set.of(shTaladroId), ids(engine.search("taladro", List.of(adminId), 10,
                "SECOND_HAND", "herramientas"), "SECOND_HAND"));
        assertEquals(400, mvc.perform(get("/api/search/nearby").param("q", "zapatos")
                .param("lat", "10.98").param("lng", "-74.78").param("productType", "USED"))
                .andReturn().getResponse().getStatus());
    }
}
