package com.apiproject.services.search.embedding;

import java.util.List;

/**
 * Convierte texto en vectores (embeddings) para la busqueda semantica. Textos parecidos en
 * significado dan vectores cercanos por coseno ("tenis para correr" ~ "zapatillas running").
 * <p>
 * Implementacion real: {@link OpenAiCompatibleEmbeddingClient}. Sin proveedor configurado,
 * {@link #isEnabled()} es false y la busqueda queda solo por texto.
 */
public interface EmbeddingClient {

    boolean isEnabled();

    /** Modelo que genero los vectores (se guarda con cada fila para re-embeber al cambiarlo). */
    String model();

    /** Largo de cada vector; debe coincidir con vector(768) de V25. */
    int dimensions();

    /** Embebe textos de productos (documentos). Mismo orden que la entrada. */
    List<float[]> embedDocuments(List<String> texts);

    /** Embebe lo que escribio el usuario (algunos modelos usan un prefijo distinto para consultas). */
    float[] embedQuery(String text);
}
