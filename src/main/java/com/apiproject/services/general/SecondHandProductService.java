package com.apiproject.services.general;

import com.apiproject.DTOs.General.ShProductCardResponseDTO;
import com.apiproject.DTOs.General.ShProductRequestDTO;
import com.apiproject.DTOs.General.ShProductResponseDTO;
import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.events.ProductContentChangedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import io.micrometer.common.lang.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import static org.springframework.http.HttpStatus.FORBIDDEN;

/**
 * Productos de segunda mano de cada tienda: CRUD del admin y catalogo publico. Aqui no hay cache;
 * los listados salen paginados directo de la BD como tarjetas (proyecciones livianas).
 */
@Service
@RequiredArgsConstructor
public class SecondHandProductService {
    private final SecondHandProductRepository secondHandProductRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    /** Catalogo publico de segunda mano: solo activos con al menos una imagen (una fila por producto, con su primera imagen). */
    @Transactional(readOnly = true)
    public Page<ShProductCardResponseDTO> findActiveCatalog(String category, String search, Pageable pageable) {
        return secondHandProductRepository.findActiveCatalogCards(normalize(category), normalize(search), pageable)
                .map(ShProductCardResponseDTO::fromProjection);
    }

    // Productos de segunda mano del admin para su panel, con busqueda opcional por texto
    @Transactional(readOnly = true)
    public Page<ShProductCardResponseDTO> findAllByOwner(Long adminId, String search, Pageable pageable) {
        return secondHandProductRepository.findAdminCards(adminId, normalize(search), pageable)
                .map(ShProductCardResponseDTO::fromProjection);
    }

    // Detalle completo de un producto propio (403 si es de otro admin)
    @Transactional(readOnly = true)
    public ShProductResponseDTO findByIdOwned(Long id, Long adminId) {
        SecondHandProduct product = secondHandProductRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand product not found: " + id));
        requireOwner(product, adminId);
        return ShProductResponseDTO.fromEntity(product);
    }

    // Crea el producto ya activo y avisa para indexarlo en la busqueda
    @Transactional
    public ShProductResponseDTO save(@NonNull ShProductRequestDTO request, Long adminId) {
        SecondHandProduct product = new SecondHandProduct();
        product.setName(request.name());
        product.setPrice(normalizePrice(request.price(), true));
        product.setStock(request.stock());
        product.setCategory(request.category());
        product.setDescription(request.description());
        product.setTimeOfUse(request.timeOfUse());
        product.setLevelOfSecondHandProduct(request.levelOfSecondHandProduct());
        UserAdmin userAdmin = userRepository.getReferenceById(adminId);
        product.setUserAdmin(userAdmin);
        product.setActive(true);
        SecondHandProduct saved = secondHandProductRepository.save(product);
        publishContentChanged(saved.getId());
        return ShProductResponseDTO.fromEntity(saved);
    }

    // Edita un producto propio; lo que llegue null se deja igual (menos la descripcion)
    @Transactional
    public ShProductResponseDTO updateProduct(Long id, @NonNull ShProductRequestDTO request, Long adminId) {
        SecondHandProduct existing = secondHandProductRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand product not found: " + id));
        requireOwner(existing, adminId);

        Optional.ofNullable(request.name()).ifPresent(existing::setName);
        Optional.ofNullable(normalizePrice(request.price(), false)).ifPresent(existing::setPrice);
        Optional.ofNullable(request.stock()).ifPresent(existing::setStock);
        Optional.ofNullable(request.category()).ifPresent(existing::setCategory);
        Optional.ofNullable(request.timeOfUse()).ifPresent(existing::setTimeOfUse);
        Optional.ofNullable(request.levelOfSecondHandProduct()).ifPresent(existing::setLevelOfSecondHandProduct);
        existing.setDescription(request.description());

        ShProductResponseDTO saved = ShProductResponseDTO.fromEntity(secondHandProductRepository.save(existing));
        publishContentChanged(id);
        return saved;
    }

    /** Precio > 0 con 2 decimales (HALF_UP). Si es obligatorio y viene null responde 400. */
    private static BigDecimal normalizePrice(BigDecimal price, boolean required) {
        if (price == null) {
            if (required) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "price es obligatorio");
            }
            return null;
        }
        if (price.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "price debe ser mayor a cero");
        }
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    /** Borrado suave: deja el producto inactivo sin perder historial de ventas. */
    @Transactional
    public void deleteProductSafe(Long id, Long adminId) {
        SecondHandProduct product = secondHandProductRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand product not found: " + id));
        requireOwner(product, adminId);
        product.setActive(false);
        secondHandProductRepository.save(product);
        publishContentChanged(id);
    }

    /** Recalcular (o borrar) su embedding de busqueda despues del commit (ver ProductEmbeddingListener). */
    private void publishContentChanged(Long productId) {
        eventPublisher.publishEvent(new ProductContentChangedEvent(
                ProductSearchHitDTO.SECOND_HAND, productId));
    }

    /** Referencia del producto validando que sea del admin (usado por el servicio de imagenes). */
    public SecondHandProduct findOwnedReference(Long productId, Long adminId) {
        if (!secondHandProductRepository.existsByIdAndOwner(productId, adminId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes modificar productos de otro usuario admin");
        }
        return secondHandProductRepository.getReferenceById(productId);
    }

    // ================= Helpers =================

    private void requireOwner(SecondHandProduct product, Long adminId) {
        Long ownerId = product.getUserAdmin() != null ? product.getUserAdmin().getId() : null;
        if (ownerId == null || !ownerId.equals(adminId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes modificar productos de otro usuario admin");
        }
    }

    // Texto vacio = sin filtro (null), asi la query no filtra por ese campo
    static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }
}
