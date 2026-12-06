package com.apiproject.services.general;

import com.apiproject.DTOs.Admin.UserAdminDTO;
import com.apiproject.DTOs.General.ProductRequestDTO;
import com.apiproject.DTOs.General.ProductResponseDTO;
import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.config.AfterCommit;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.Product;
import com.apiproject.events.ProductContentChangedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.general.ProductRepository;
import io.micrometer.common.lang.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@RequiredArgsConstructor
public class ProductService {
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final CacheManager cacheManager;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_BY_ADMIN, key = "#adminId", sync = true)
    public List<ProductResponseDTO> findAll(Long adminId) {
        return productRepository.findAllByUserAdminIdWithImages(adminId).stream()
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES, key = "'all'", sync = true)
    public List<ProductResponseDTO> findAllActiveWithImages() {
        return productRepository.findAllActiveWithImages().stream()
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_BY_CATEGORY, key = "#category.toLowerCase()", sync = true)
    public List<ProductResponseDTO> findAllByCategoryIgnoreCase(String category) {
        return productRepository.findAllByCategoryIgnoreCaseWithImages(category).stream()
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }

    /** Catalogo por categoria paginado en la BD: pagina de ids y luego sus imagenes (sin JOIN FETCH paginado). */
    @Transactional(readOnly = true)
    public Page<ProductResponseDTO> findPageByCategory(
            String category, Pageable pageable) {
        Page<Long> ids = productRepository.findActiveIdsByCategory(category, pageable);
        if (ids.isEmpty()) {
            return ids.map(id -> null);
        }
        Map<Long, Product> byId = productRepository.findAllWithImagesByIdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        return ids.map(id -> ProductResponseDTO.fromEntity(byId.get(id)));
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCT_BY_ID, key = "#id", sync = true)
    public List<ProductResponseDTO> findAllById(Long id) {
        return productRepository.findByIdWithImages(id)
                .map(ProductResponseDTO::fromEntity)
                .stream()
                .toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCT_BY_NAME, key = "#name.toLowerCase()", sync = true)
    public ProductResponseDTO findByNameIgnoreCase(String name) {
        Product product = productRepository.findByNameIgnoreCaseWithImages(name)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + name));
        return ProductResponseDTO.fromEntity(product);
    }

    @Caching(evict = {
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_ADMIN, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_WITH_IMAGES_BY_ADMIN, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_CATEGORY, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_PAGE, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_RELATED, allEntries = true)
    })
    @Transactional
    public ProductResponseDTO save(@NonNull ProductRequestDTO request, Long adminId) {
        Product product = new Product();
        product.setName(request.name());
        product.setPrice(normalizePrice(request.price(), true));
        product.setStock(request.stock());
        product.setCategory(request.category());
        product.setDescription(request.description());
        UserAdmin userAdmin = userRepository.getReferenceById(adminId);
        product.setUserAdmin(userAdmin);
        Product saved = productRepository.save(product);
        publishContentChanged(saved.getId());
        return ProductResponseDTO.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_ACTIVE_PAGE, key = "#pageSize", sync = true)
    public Page<ProductResponseDTO> findByActiveTrue(int pageSize) {
        Pageable firstPageByName = PageRequest.of(0, pageSize, Sort.by("name").ascending());
        Page<Long> idPage = productRepository.findActiveProductIds(firstPageByName);

        if (idPage.isEmpty()) {
            return Page.empty(firstPageByName);
        }

        Map<Long, Product> productsById = productRepository.findAllWithImagesByIdIn(idPage.getContent()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<ProductResponseDTO> content = idPage.getContent().stream()
                .map(productsById::get)
                .filter(Objects::nonNull)
                .map(ProductResponseDTO::fromEntity)
                .toList();

        return new PageImpl<>(content, firstPageByName, idPage.getTotalElements());
    }

    @Caching(evict = {
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_ADMIN, key = "#adminId"),
            @CacheEvict(value = CacheConstants.PRODUCTS_WITH_IMAGES_BY_ADMIN, key = "#adminId"),
            @CacheEvict(value = CacheConstants.PRODUCT_BY_ID, key = "#id"),
            @CacheEvict(value = CacheConstants.PRODUCT_ADMIN, key = "#id"),
            @CacheEvict(value = CacheConstants.PRODUCT_BY_NAME, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_CATEGORY, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_PAGE, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_RELATED, allEntries = true)
    })
    @Transactional
    public ProductResponseDTO updateProduct(Long id, @NonNull ProductRequestDTO request, Long adminId) {
        Product existing = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        validateOwner(existing, adminId);

        Optional.ofNullable(request.name()).ifPresent(existing::setName);
        Optional.ofNullable(normalizePrice(request.price(), false)).ifPresent(existing::setPrice);
        Optional.ofNullable(request.stock()).ifPresent(existing::setStock);
        Optional.ofNullable(request.category()).ifPresent(existing::setCategory);
        existing.setDescription(request.description());

        ProductResponseDTO saved = ProductResponseDTO.fromEntity(productRepository.save(existing));
        publishContentChanged(id);
        return saved;
    }

    @Caching(evict = {
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_ADMIN, key = "#adminId"),
            @CacheEvict(value = CacheConstants.PRODUCTS_WITH_IMAGES_BY_ADMIN, key = "#adminId"),
            @CacheEvict(value = CacheConstants.PRODUCT_BY_ID, key = "#id"),
            @CacheEvict(value = CacheConstants.PRODUCT_ADMIN, key = "#id"),
            @CacheEvict(value = CacheConstants.PRODUCT_BY_NAME, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_BY_CATEGORY, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_ACTIVE_PAGE, allEntries = true),
            @CacheEvict(value = CacheConstants.PRODUCTS_RELATED, allEntries = true)
    })
    @Transactional
    public void deleteProductSafe(Long id, Long adminId) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        validateOwner(product, adminId);
        product.setActive(false);
        productRepository.save(product);
        publishContentChanged(id);
    }

    /** Recalcular su embedding de busqueda despues del commit (ver ProductEmbeddingListener). */
    private void publishContentChanged(Long productId) {
        eventPublisher.publishEvent(new ProductContentChangedEvent(
                ProductSearchHitDTO.NEW, productId));
    }

    public Product findUser(Long id, Long adminId) {
        if (!productRepository.existsByIdAndUserAdmin_Id(id, adminId)) {
            throw new ResponseStatusException(
                    FORBIDDEN,
                    "No puedes modificar productos de otro usuario admin");
        }
        return productRepository.getReferenceById(id);
    }

    private void validateOwner(Product product, Long adminId) {
        Long ownerId = product.getUserAdmin() != null ? product.getUserAdmin().getId() : null;
        if (ownerId == null || !ownerId.equals(adminId)) {
            throw new ResponseStatusException(
                    FORBIDDEN,
                    "No puedes modificar productos de otro usuario admin");
        }
    }

    // ================= Caché compartida fuera del CRUD =================

    /**
     * Refresca las caches de producto después de una compra (el stock cambió).
     * <p>
     * {@code productById} se reescribe con el DTO actualizado (equivale a {@code @CachePut}) y
     * {@code productByName} se evicta por nombre; las listas/paginados se evictan para que se
     * recarguen desde la base de datos y no queden datos fantasmas.
     */
    /** Precio > 0 con 2 decimales (HALF_UP). Si es obligatorio y viene null responde 400. */
    private static BigDecimal normalizePrice(BigDecimal price, boolean required) {
        if (price == null) {
            if (required) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "price es obligatorio");
            }
            return null;
        }
        if (price.signum() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "price debe ser mayor a cero");
        }
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    public void refreshCachesAfterStockChange(Collection<Product> products) {
        if (products == null || products.isEmpty()) {return;}

        // Los DTOs y las keys se arman YA (dentro de la transaccion, con la entidad cargada);
        // la cache se toca solo tras el commit para que una lectura concurrente no re-cachee el stock viejo.
        Map<Long, List<ProductResponseDTO>> freshById = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>();
        for (Product product : products) {
            if (product == null || product.getId() == null) {continue;}
            freshById.put(product.getId(), List.of(ProductResponseDTO.fromEntity(product)));
            if (product.getName() != null) {
                names.add(product.getName().toLowerCase());
            }
        }

        Set<Long> adminIds = products.stream()
                .map(product -> product != null && product.getUserAdmin() != null
                        ? product.getUserAdmin().getId()
                        : null)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        AfterCommit.run(() -> {
            Cache byId = cacheManager.getCache(CacheConstants.PRODUCT_BY_ID);
            Cache byName = cacheManager.getCache(CacheConstants.PRODUCT_BY_NAME);
            if (byId != null) {
                freshById.forEach(byId::put);
            }
            if (byName != null) {
                names.forEach(byName::evict);
            }
            evictCollectionCaches(adminIds);
        });
    }

    /** Invalida las caches de producto cuando cambian sus imágenes (subida o borrado). */
    public void evictProductCaches(Long productId, Long adminId) {
        evictKey(CacheConstants.PRODUCT_BY_ID, productId);
        evictAll(CacheConstants.PRODUCT_BY_NAME);
        evictCollectionCaches(adminId == null ? Set.of() : Set.of(adminId));
    }

    private void evictCollectionCaches(Set<Long> adminIds) {
        adminIds.forEach(adminId -> {
            evictKey(CacheConstants.PRODUCTS_BY_ADMIN, adminId);
            evictKey(CacheConstants.PRODUCTS_WITH_IMAGES_BY_ADMIN, adminId);
        });
        evictAll(CacheConstants.PRODUCTS_ACTIVE_WITH_IMAGES);
        evictAll(CacheConstants.PRODUCTS_BY_CATEGORY);
        evictAll(CacheConstants.PRODUCTS_ACTIVE_PAGE);
        evictAll(CacheConstants.PRODUCTS_RELATED);
    }

    private void evictKey(String cacheName, Object key) {
        if (key == null) {return;}
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.evict(key);
        }
    }

    private void evictAll(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_WITH_IMAGES_BY_ADMIN, key = "#adminId", sync = true)
    public List<ProductResponseDTO> findAllWithImages(Long adminId) {
        return productRepository.findAllWithImagesByUserAdminId(adminId).stream()
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }

    public static final int RELATED_DEFAULT_LIMIT = 8;
    public static final int RELATED_MAX_LIMIT = 20;

    /**
     * Productos relacionados: activos, misma categoria y mismo admin que {@code productId},
     * sin incluirlo. Dos pasos (ids con LIMIT en la BD + JOIN FETCH de imagenes) para no
     * paginar en memoria sobre una coleccion, igual que {@link #findByActiveTrue(int)}.
     */
    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCTS_RELATED, key = "#productId + '-' + #limit", sync = true)
    public List<ProductResponseDTO> findRelated(Long productId, int limit) {
        if (limit < 1 || limit > RELATED_MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit debe estar entre 1 y " + RELATED_MAX_LIMIT);
        }
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        if (product.getCategory() == null || product.getUserAdmin() == null) {
            return List.of();
        }

        List<Long> ids = productRepository.findRelatedProductIds(
                product.getCategory(), product.getUserAdmin().getId(), productId, PageRequest.of(0, limit));
        if (ids.isEmpty()) {
            return List.of();
        }

        Map<Long, Product> productsById = productRepository.findAllWithImagesByIdIn(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        return ids.stream()
                .map(productsById::get)
                .filter(Objects::nonNull)
                .map(ProductResponseDTO::fromEntity)
                .toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PRODUCT_ADMIN, key = "#productId", sync = true)
    public UserAdminDTO showUserAdmin(Long productId) {

        Product product = productRepository.findById(productId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product not found"));

        if (!product.isActive()) {
            throw new IllegalArgumentException("Product is not active");
        }

        return UserAdminDTO.fromEntity(product.getUserAdmin());
    }
}
