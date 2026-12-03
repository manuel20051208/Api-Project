package com.apiproject.services.search.embedding;

/**
 * El proveedor de embeddings no respondio, respondio un error o algo con otra forma. Quien llama
 * decide: la busqueda cae a solo texto y el indexado lo reintenta en la siguiente pasada.
 */
public class EmbeddingUnavailableException extends RuntimeException {
    public EmbeddingUnavailableException(String message) {
        super(message);
    }

    public EmbeddingUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
