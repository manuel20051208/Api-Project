package com.apiproject.services.general;

import com.apiproject.DTOs.General.ProductFavoriteResponseDTO;
import com.apiproject.entities.general.Product;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.general.ProductFavoriteRepository;
import com.apiproject.repositories.general.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Favoritos persistentes del cliente (reemplazan el localStorage del front). Sin cache: lecturas baratas por indice. */
@Service
@RequiredArgsConstructor
public class ProductFavoriteService {

    static final int MAX_SIZE = 50;

    private final ProductFavoriteRepository productFavoriteRepository;
    private final ProductRepository productRepository;

    // Favoritos del cliente paginados, con los datos del producto para pintar la tarjeta
    @Transactional(readOnly = true)
    public Page<ProductFavoriteResponseDTO> findMine(Long clientId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new ResponseStatusException(BAD_REQUEST, "page debe ser >= 0 y size entre 1 y " + MAX_SIZE);
        }
        return productFavoriteRepository.findByClientId(clientId, PageRequest.of(page, size))
                .map(ProductFavoriteResponseDTO::fromProjection);
    }

    // Solo los ids, para que el front marque el corazon en los listados sin traer todo el producto
    @Transactional(readOnly = true)
    public List<Long> findMyProductIds(Long clientId) {
        return productFavoriteRepository.findProductIdsByClientId(clientId);
    }

    /** Marca un producto activo como favorito. Idempotente: true si se creo, false si ya estaba. */
    @Transactional
    public boolean add(Long clientId, Long productId) {
        boolean activeProduct = productRepository.findById(productId)
                .map(Product::isActive)
                .orElse(false);
        if (!activeProduct) {
            throw new ResourceNotFoundException("Product not found: " + productId);
        }
        // insertIfAbsent no truena si ya existia (ON CONFLICT): 1 fila = nuevo, 0 = ya estaba
        return productFavoriteRepository.insertIfAbsent(clientId, productId) > 0;
    }

    /** Quita el favorito. Idempotente: si no existia no falla. */
    @Transactional
    public void remove(Long clientId, Long productId) {
        productFavoriteRepository.deleteByClientAndProduct(clientId, productId);
    }
}
