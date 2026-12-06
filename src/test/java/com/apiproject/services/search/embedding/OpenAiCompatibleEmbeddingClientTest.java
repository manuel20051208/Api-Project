package com.apiproject.services.search.embedding;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Formato de la API de embeddings (estilo OpenAI) sin red, con vectores de 3 dimensiones. */
class OpenAiCompatibleEmbeddingClientTest {

    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder().baseUrl("http://emb.test/v1");
        server = MockRestServiceServer.bindTo(builder).build();
    }

    private OpenAiCompatibleEmbeddingClient client(int batchSize) {
        return new OpenAiCompatibleEmbeddingClient(builder.build(), true, "modelo-x", 3, true,
                "search_query: ", "search_document: ", batchSize);
    }

    @Test
    void embedDocuments_lotes_prefijo_ordenPorIndex_yNormaliza() {
        server.expect(once(), requestTo("http://emb.test/v1/embeddings"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.model").value("modelo-x"))
                .andExpect(jsonPath("$.dimensions").value(3))
                .andExpect(jsonPath("$.input[0]").value("search_document: uno"))
                .andExpect(jsonPath("$.input.length()").value(2))
                // el proveedor puede responder desordenado: manda index
                .andRespond(withSuccess("""
                        {"object":"list","data":[
                          {"object":"embedding","index":1,"embedding":[0,3,4]},
                          {"object":"embedding","index":0,"embedding":[2,0,0]}],
                         "model":"modelo-x","usage":{"prompt_tokens":4,"total_tokens":4}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo("http://emb.test/v1/embeddings"))
                .andExpect(jsonPath("$.input.length()").value(1))
                .andRespond(withSuccess("""
                        {"data":[{"index":0,"embedding":[0,0,5]}]}
                        """, MediaType.APPLICATION_JSON));

        List<float[]> out = client(2).embedDocuments(List.of("uno", "dos", "tres"));

        server.verify();
        assertEquals(3, out.size());
        assertArrayEquals(new float[]{1, 0, 0}, out.get(0));
        assertArrayEquals(new float[]{0, 0.6f, 0.8f}, out.get(1), 1e-6f);
        assertArrayEquals(new float[]{0, 0, 1}, out.get(2));
    }

    /**
     * Gemini (endpoint OpenAI-compatible) omite "index" cuando vale 0 (protobuf no serializa el valor
     * por defecto). Con Jackson 3 un primitivo ausente fallaba (FAIL_ON_NULL_FOR_PRIMITIVES) y en
     * produccion todo el reindexado moria con "El proveedor de embeddings fallo: RestClientException".
     */
    @Test
    void embedDocuments_aceptaIndexAusenteComoCero_formatoGemini() {
        server.expect(once(), requestTo("http://emb.test/v1/embeddings"))
                .andRespond(withSuccess("""
                        {"object":"list","data":[
                          {"object":"embedding","embedding":[2,0,0]},
                          {"object":"embedding","embedding":[0,3,4],"index":1}],
                         "model":"gemini-embedding-001"}
                        """, MediaType.APPLICATION_JSON));

        List<float[]> out = client(8).embedDocuments(List.of("uno", "dos"));

        server.verify();
        assertArrayEquals(new float[]{1, 0, 0}, out.get(0));
        assertArrayEquals(new float[]{0, 0.6f, 0.8f}, out.get(1), 1e-6f);
    }

    @Test
    void embedQuery_usaElPrefijoDeConsulta() {
        server.expect(requestTo("http://emb.test/v1/embeddings"))
                .andExpect(content().string(Matchers.containsString("search_query: tenis")))
                .andRespond(withSuccess("{\"data\":[{\"index\":0,\"embedding\":[1,1,0]}]}", MediaType.APPLICATION_JSON));

        float[] v = client(32).embedQuery("tenis");

        assertEquals(1.0, Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]), 1e-6);
    }

    @Test
    void dimensionDistinta_errorDelProveedor_yApagado_lanzanEmbeddingUnavailable() {
        server.expect(requestTo("http://emb.test/v1/embeddings"))
                .andRespond(withSuccess("{\"data\":[{\"index\":0,\"embedding\":[1,1]}]}", MediaType.APPLICATION_JSON));
        assertThrows(EmbeddingUnavailableException.class, () -> client(32).embedQuery("x"));

        server.reset();
        server.expect(requestTo("http://emb.test/v1/embeddings")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThrows(EmbeddingUnavailableException.class, () -> client(32).embedQuery("x"));

        OpenAiCompatibleEmbeddingClient off = new OpenAiCompatibleEmbeddingClient(null, false, "m", 3, true, "", "", 8);
        assertFalse(off.isEnabled());
        assertThrows(EmbeddingUnavailableException.class, () -> off.embedQuery("x"));
    }
}
