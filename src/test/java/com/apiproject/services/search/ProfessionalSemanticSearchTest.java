package com.apiproject.services.search;

import com.apiproject.DTOs.Professional.NearbyProfessionalDTO;
import com.apiproject.DTOs.Professional.NearbyProfessionalSearchResponseDTO;
import com.apiproject.services.search.embedding.EmbeddingClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Busqueda semantica de profesionales contra pgvector real: solo corre si la base lo tiene (CI,
 * imagen pgvector/pgvector). Proveedor de embeddings falso y determinista: las palabras del mismo
 * "tema" caen en la misma dimension, asi "mi nevera no enfria" queda cerca de un tecnico en
 * refrigeracion sin compartir palabras. Sin @Transactional: la consulta vectorial corre en su propia
 * transaccion y debe ver los datos, asi que se borran al final.
 */
@SpringBootTest
class ProfessionalSemanticSearchTest {

    private static final String TAG = "prof-semantic";
    private static final int DIM = 768;
    private static final Map<String, Integer> TOPICS = Map.ofEntries(
            Map.entry("nevera", 0), Map.entry("enfria", 0), Map.entry("refrigeracion", 0),
            Map.entry("refrigeradores", 0), Map.entry("congeladores", 0),
            Map.entry("tuberia", 1), Map.entry("fuga", 1), Map.entry("plomero", 1), Map.entry("goteras", 1));

    @Autowired private JdbcTemplate jdbc;
    @Autowired private NearbyProfessionalSearchService service;
    @Autowired private ProfessionalEmbeddingIndexer indexer;
    @Autowired private ProfessionalVectorStoreStatus vectorStatus;
    @MockitoBean private EmbeddingClient embeddingClient;

    private long fridgeTech;
    private long plumber;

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
        n = n == 0 ? 1 : Math.sqrt(n);
        for (int i = 0; i < DIM; i++) {
            v[i] = (float) (v[i] / n);
        }
        return v;
    }

    @BeforeEach
    void setUp() {
        cleanup();
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.model()).thenReturn("fake-768");
        when(embeddingClient.dimensions()).thenReturn(DIM);
        when(embeddingClient.embedQuery(anyString())).thenAnswer(inv -> fakeEmbedding(inv.getArgument(0)));
        when(embeddingClient.embedDocuments(anyList())).thenAnswer(inv ->
                ((List<String>) inv.getArgument(0)).stream().map(ProfessionalSemanticSearchTest::fakeEmbedding).toList());
        fridgeTech = profile("fridge", "Tecnico en refrigeracion", "REFRIGERACION",
                "Reparo refrigeradores y congeladores a domicilio");
        plumber = profile("pipes", "Plomero", "PLOMERIA", "Arreglo goteras y tuberia");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE email LIKE ?", "%-" + TAG + "@test.local"); // cascade: perfiles y vectores
    }

    private long profile(String owner, String headline, String category, String bio) {
        long adminId = jdbc.queryForObject("""
                INSERT INTO users (full_name, email, password, latitude, longitude, store_enabled, services_enabled)
                VALUES (?, ?, 'x', -46.0, -131.0, FALSE, TRUE) RETURNING id
                """, Long.class, owner, owner + "-" + TAG + "@test.local");
        return jdbc.queryForObject("""
                INSERT INTO professional_profiles (admin_id, display_name, headline, category, bio)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, Long.class, adminId, owner, headline, category, bio);
    }

    @Test
    void encuentraPorSignificado_indexaUnaVez_yBorraAlDesactivar() {
        assumeTrue(vectorStatus.refresh(), "la base no tiene pgvector: se prueba solo en CI");
        assertTrue(vectorStatus.semanticEnabled());

        assertTrue(indexer.reindex(fridgeTech));
        assertTrue(indexer.reindex(plumber));
        assertFalse(indexer.reindex(fridgeTech), "sin cambios no se vuelve a llamar al proveedor");

        NearbyProfessionalSearchResponseDTO result = service.search("mi nevera no enfria", -46.0, -131.0,
                5.0, null, null, null, null);
        assertEquals("HYBRID", result.mode());
        assertFalse(result.results().isEmpty());
        NearbyProfessionalDTO first = result.results().getFirst();
        assertEquals(fridgeTech, first.profileId());
        assertEquals("SEMANTIC", first.matchedBy()); // ninguna palabra en comun con su perfil
        assertTrue(result.results().stream().noneMatch(r -> r.profileId() == plumber),
                "el plomero no se parece: queda bajo min-similarity");

        jdbc.update("UPDATE professional_profiles SET active = FALSE WHERE id = ?", fridgeTech);
        assertFalse(indexer.reindex(fridgeTech));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM professional_embeddings WHERE profile_id = ?",
                Integer.class, fridgeTech));
    }
}
