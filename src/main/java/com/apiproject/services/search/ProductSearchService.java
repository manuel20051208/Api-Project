package com.apiproject.services.search;

import com.apiproject.DTOs.Search.ProductSearchResponseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Set;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * GET /api/search/products: valida y delega en {@link ProductSearchEngine}. Sin cache de resultados:
 * el catalogo cambia (stock, altas, bajas) y la parte cara, el embedding de la consulta, ya se cachea
 * en el motor.
 */
@Service
@RequiredArgsConstructor
public class ProductSearchService {

    public static final int MIN_QUERY = 2;
    public static final int MAX_QUERY = 200;
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 50;

    private final ProductSearchEngine engine;

    // Normalizamos la consulta y devolvemos resultados con el modo de busqueda usado.
    public ProductSearchResponseDTO search(String q, Integer limit) {
        return search(q, limit, null, null);
    }

    // Normalizamos la consulta y devolvemos resultados con el modo de busqueda usado.
    public ProductSearchResponseDTO search(String q, Integer limit, String productType, String category) {
        String query = normalizeQuery(q);
        int max = limit != null ? limit : DEFAULT_LIMIT;
        if (max < 1 || max > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + MAX_LIMIT);
        }
        return new ProductSearchResponseDTO(query,
                engine.semanticAvailable() ? ProductSearchResponseDTO.HYBRID : ProductSearchResponseDTO.TEXT,
                engine.search(query, null, max, normalizeProductType(productType), normalizeCategory(category)));
    }

    // Indicamos al cliente si puede usar la busqueda por significado.
    public boolean semanticAvailable() {
        return engine.semanticAvailable();
    }

    /** trim + espacios repetidos a uno; 2..200 caracteres. Tambien lo puede usar la busqueda cercana. */
    public static String normalizeQuery(String q) {
        String query = q == null ? "" : q.trim().replaceAll("\\s+", " ");
        if (query.length() < MIN_QUERY || query.length() > MAX_QUERY) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "q debe tener entre " + MIN_QUERY + " y " + MAX_QUERY + " caracteres");
        }
        return query;
    }

    // Validamos el tipo de producto para aplicar el filtro esperado.
    public static String normalizeProductType(String value) {
        String type = value == null ? "ALL" : value.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ALL", "NEW", "SECOND_HAND").contains(type)) {
            throw new ResponseStatusException(BAD_REQUEST, "productType debe ser NEW, SECOND_HAND o ALL");
        }
        return type;
    }

    // Limpiamos la categoria antes de filtrar resultados.
    public static String normalizeCategory(String value) {
        if (value == null) return null;
        String category = value.trim();
        if (category.isEmpty() || category.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "category debe tener entre 1 y 100 caracteres");
        }
        return category;
    }
}
