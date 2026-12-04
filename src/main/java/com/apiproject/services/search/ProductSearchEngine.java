package com.apiproject.services.search;

import com.apiproject.DTOs.Search.ProductSearchHitDTO;

import java.util.Collection;
import java.util.List;

/**
 * Busqueda de productos activos (nuevos y de segunda mano) por lo que el usuario escribe.
 * <p>
 * Hibrida: combina la busqueda semantica (embeddings en pgvector, encuentra "zapatillas" cuando
 * escriben "tenis para correr") con la de texto (pg_trgm, encuentra codigos y nombres exactos) por
 * Reciprocal Rank Fusion. Si no hay pgvector o no hay proveedor de embeddings configurado, responde
 * solo con texto: nunca falla por eso.
 */
public interface ProductSearchEngine {

    /**
     * @param query    texto ya validado (2..200 caracteres, sin espacios a los lados)
     * @param adminIds si no es null, solo productos de esas tiendas (vacio = ningun resultado)
     * @param limit    maximo de resultados (ya validado por quien llama)
     * @return mas relevantes primero
     */
    List<ProductSearchHitDTO> search(String query, Collection<Long> adminIds, int limit);

    /** Filtros opcionales; el metodo original conserva compatibilidad con los consumidores existentes. */
    default List<ProductSearchHitDTO> search(String query, Collection<Long> adminIds, int limit,
                                             String productType, String category) {
        return search(query, adminIds, limit);
    }

    /** true si la busqueda semantica esta activa (pgvector + proveedor de embeddings). */
    boolean semanticAvailable();
}
