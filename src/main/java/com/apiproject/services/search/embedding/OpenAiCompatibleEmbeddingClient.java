package com.apiproject.services.search.embedding;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Embeddings por HTTP con la API de OpenAI ({@code POST {base-url}/embeddings}), que tambien hablan
 * Ollama ({@code http://localhost:11434/v1}), Mistral, Together, LM Studio, vLLM, etc. Se elige el
 * proveedor solo con variables de entorno ({@code EMBEDDINGS_*}); sin {@code EMBEDDINGS_BASE_URL}
 * queda apagado.
 * <ul>
 *   <li>Manda los textos en lotes de {@code batch-size} (una llamada por lote, no una por producto).</li>
 *   <li>Pide {@code dimensions} (768) si el proveedor lo soporta; si devuelve otro largo, es error: el
 *       indice de pgvector tiene dimension fija.</li>
 *   <li>Normaliza cada vector a largo 1: con coseno el resultado es el mismo y evita sorpresas de
 *       proveedores que no normalizan.</li>
 *   <li>La API key va solo en el header y nunca se escribe en logs.</li>
 * </ul>
 */
@Slf4j
@Component
public class OpenAiCompatibleEmbeddingClient implements EmbeddingClient {

    private final RestClient client;
    private final boolean enabled;
    private final String model;
    private final int dimensions;
    private final boolean sendDimensions;
    private final String queryPrefix;
    private final String documentPrefix;
    private final int batchSize;

    @Autowired
    public OpenAiCompatibleEmbeddingClient(
            @Value("${app.embeddings.base-url:}") String baseUrl,
            @Value("${app.embeddings.api-key:}") String apiKey,
            @Value("${app.embeddings.model:text-embedding-3-small}") String model,
            @Value("${app.embeddings.dimensions:768}") int dimensions,
            @Value("${app.embeddings.send-dimensions:true}") boolean sendDimensions,
            @Value("${app.embeddings.query-prefix:}") String queryPrefix,
            @Value("${app.embeddings.document-prefix:}") String documentPrefix,
            @Value("${app.embeddings.batch-size:32}") int batchSize,
            @Value("${app.embeddings.timeout-seconds:15}") long timeoutSeconds) {
        this(buildClient(baseUrl, apiKey, timeoutSeconds), StringUtils.hasText(baseUrl), model, dimensions,
                sendDimensions, queryPrefix, documentPrefix, batchSize);
        if (enabled) {
            log.info("Embeddings activos: modelo {} ({} dimensiones)", model, dimensions);
        } else {
            log.info("EMBEDDINGS_BASE_URL no configurado: la busqueda de productos es solo por texto");
        }
    }

    /** Para tests: un RestClient ya armado (p.ej. con MockRestServiceServer). */
    OpenAiCompatibleEmbeddingClient(RestClient client, boolean enabled, String model, int dimensions,
                                    boolean sendDimensions, String queryPrefix, String documentPrefix, int batchSize) {
        this.client = client;
        this.enabled = enabled;
        this.model = model;
        this.dimensions = dimensions;
        this.sendDimensions = sendDimensions;
        this.queryPrefix = queryPrefix == null ? "" : queryPrefix;
        this.documentPrefix = documentPrefix == null ? "" : documentPrefix;
        this.batchSize = Math.max(1, Math.min(batchSize, 256));
    }

    private static RestClient buildClient(String baseUrl, String apiKey, long timeoutSeconds) {
        if (!StringUtils.hasText(baseUrl)) {
            return null;
        }
        // HttpURLConnection como OsrmClient: el cliente JDK pide gzip y falla al descomprimir con algunos servidores
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(1, timeoutSeconds)));
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(factory)
                .baseUrl(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl)
                .defaultHeader(HttpHeaders.ACCEPT_ENCODING, "identity");
        if (StringUtils.hasText(apiKey)) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        }
        return builder.build();
    }

    @Override
    // Revisamos si hay proveedor configurado antes de intentar una llamada.
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    // Devolvemos el modelo configurado para identificar los vectores guardados.
    public String model() {
        return model;
    }

    @Override
    // Devolvemos la dimension esperada para validar la respuesta del proveedor.
    public int dimensions() {
        return dimensions;
    }

    @Override
    // Enviamos textos por lotes y conservamos el orden de sus vectores.
    public List<float[]> embedDocuments(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += batchSize) {
            List<String> batch = texts.subList(from, Math.min(texts.size(), from + batchSize)).stream()
                    .map(t -> documentPrefix + t)
                    .toList();
            out.addAll(call(batch));
        }
        return out;
    }

    @Override
    // Convertimos la consulta en un vector para compararla con el indice.
    public float[] embedQuery(String text) {
        return call(List.of(queryPrefix + text)).getFirst();
    }

    private List<float[]> call(List<String> inputs) {
        if (!enabled) {
            throw new EmbeddingUnavailableException("No hay proveedor de embeddings configurado");
        }
        EmbeddingResponse body;
        try {
            body = client.post()
                    .uri("/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new EmbeddingRequest(model, inputs, sendDimensions ? dimensions : null, "float"))
                    .retrieve()
                    .body(EmbeddingResponse.class);
        } catch (RestClientException ex) {
            // sin el cuerpo de la respuesta: algunos proveedores repiten ahi parte del request
            throw new EmbeddingUnavailableException("El proveedor de embeddings fallo: " + describe(ex), ex);
        }
        if (body == null || body.data() == null || body.data().size() != inputs.size()) {
            throw new EmbeddingUnavailableException("Respuesta de embeddings incompleta");
        }
        return body.data().stream()
                .sorted(Comparator.comparingInt(EmbeddingData::position))
                .map(d -> toUnitVector(d.embedding()))
                .toList();
    }

    /**
     * Causa legible para el log SIN el cuerpo de la respuesta: status HTTP si lo hubo, si no la clase y
     * el mensaje de la causa mas profunda (p.ej. el error de Jackson al leer el JSON).
     */
    static String describe(RestClientException ex) {
        if (ex instanceof RestClientResponseException http) {
            return "HTTP " + http.getStatusCode().value();
        }
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (root == ex) {
            return ex.getClass().getSimpleName();
        }
        String msg = root.getMessage() == null ? "" : root.getMessage().lines().findFirst().orElse("");
        if (msg.length() > 200) {
            msg = msg.substring(0, 200);
        }
        return ex.getClass().getSimpleName() + " (" + root.getClass().getSimpleName() + ": " + msg + ")";
    }

    private float[] toUnitVector(List<Double> values) {
        if (values == null || values.size() != dimensions) {
            throw new EmbeddingUnavailableException("El modelo devolvio " + (values == null ? 0 : values.size())
                    + " dimensiones y se esperaban " + dimensions + " (revisa EMBEDDINGS_DIMENSIONS / EMBEDDINGS_MODEL)");
        }
        double norm = 0;
        for (Double v : values) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm == 0 || !Double.isFinite(norm)) {
            throw new EmbeddingUnavailableException("El modelo devolvio un vector nulo");
        }
        float[] out = new float[dimensions];
        for (int i = 0; i < dimensions; i++) {
            out[i] = (float) (values.get(i) / norm);
        }
        return out;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    // Mandamos al proveedor los textos y el tamaño de vector configurado.
    record EmbeddingRequest(String model, List<String> input, Integer dimensions, String encoding_format) {
    }

    // Leemos la lista de vectores que devuelve el proveedor.
    record EmbeddingResponse(List<EmbeddingData> data) {
    }

    /**
     * index es Integer: Gemini omite "index" cuando vale 0 (protobuf no serializa el valor por defecto)
     * y con Jackson 3 un int ausente falla (FAIL_ON_NULL_FOR_PRIMITIVES), lo que tumbaba todo el lote.
     */
    record EmbeddingData(Integer index, List<Double> embedding) {
        int position() {
            return index == null ? 0 : index;
        }
    }
}
