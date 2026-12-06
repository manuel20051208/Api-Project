package com.apiproject.controllers.general;

import com.apiproject.DTOs.Search.ProductSearchResponseDTO;
import com.apiproject.security.AuthenticatedUser;
import com.apiproject.services.search.ProductEmbeddingIndexer;
import com.apiproject.services.search.ProductSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Buscador de productos. Mezcla busqueda por significado (pgvector) con busqueda por texto
 * (trigramas) y fusiona los resultados: si no hay embeddings, cae a solo texto sin romper.
 * Tambien permite al admin reindexar su catalogo.
 */
@Tag(name = "Product search", description = "Busqueda de productos por significado (pgvector) y por texto")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/search")
public class ProductSearchController {

    private final ProductSearchService productSearchService;
    private final ProductEmbeddingIndexer productEmbeddingIndexer;

    @Operation(
            summary = "Buscar productos (nuevos y de segunda mano)",
            description = "Publico. q de 2 a 200 caracteres; limit opcional (default 20, max 50). Hibrida: encuentra "
                    + "por significado (\"tenis para correr\" -> zapatillas running) y por palabras/errores de tipeo, "
                    + "fusionadas por Reciprocal Rank Fusion. mode=HYBRID o TEXT (sin pgvector o sin proveedor de "
                    + "embeddings). Cada resultado trae productType (NEW|SECOND_HAND), datos de la tarjeta, tienda, "
                    + "score 0..1 y matchedBy (SEMANTIC|TEXT|BOTH). Solo productos activos."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Resultados, mas relevantes primero (puede ser vacia)"),
            @ApiResponse(responseCode = "400", description = "q vacia, muy corta o muy larga, o limit invalido")
    })
    @GetMapping("/products")
    public ProductSearchResponseDTO search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String productType,
            @RequestParam(required = false) String category) {
        return productSearchService.search(q, limit, productType, category);
    }

    @Operation(
            summary = "Reindexar la busqueda de mi catalogo",
            description = "ADMIN. Recalcula en segundo plano los embeddings de los productos activos de la tienda que "
                    + "falten o hayan cambiado (normalmente no hace falta: se indexa solo al crear/editar y cada 10 min)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Reindexado en curso (o nada que hacer si no hay busqueda semantica)"),
            @ApiResponse(responseCode = "403", description = "No es admin")
    })
    @PostMapping("/reindex")
    public ResponseEntity<Map<String, Object>> reindex(@AuthenticationPrincipal AuthenticatedUser authenticatedUser) {
        boolean semantic = productSearchService.semanticAvailable();
        if (semantic) {
            productEmbeddingIndexer.reindexStoreAsync(authenticatedUser.id());
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "semanticSearch", semantic,
                "message", semantic ? "Reindexando tu catalogo en segundo plano."
                        : "La busqueda semantica no esta activa (falta pgvector o el proveedor de embeddings)."));
    }
}
