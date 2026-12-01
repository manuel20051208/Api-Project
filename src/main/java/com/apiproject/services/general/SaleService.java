package com.apiproject.services.general;

import com.apiproject.DTOs.General.*;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.admin.Cupon;
import com.apiproject.entities.admin.CuponUsedByClients;
import com.apiproject.entities.client.UserClient;
import com.apiproject.entities.general.Product;
import com.apiproject.entities.general.Sale;
import com.apiproject.entities.general.SalesItem;
import com.apiproject.enums.Status;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.CuponRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.client.PaymentCardRepository;
import com.apiproject.repositories.general.ProductRepository;
import com.apiproject.repositories.general.SaleItemRepository;
import com.apiproject.repositories.general.SaleRepository;
import com.apiproject.services.admin.CuponService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class SaleService {
    private final SaleItemRepository saleItemRepository;
    private final ProductRepository productRepository;
    private final ClientRepository clientRepository;
    private final PaymentCardRepository paymentCardRepository;
    private final CacheManager cacheManager;
    private final SaleRepository saleRepository;
    private final CuponService cuponService;
    private final CuponRepository cuponRepository;
    private final ProductService productService;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConstants.CLIENT_HISTORY, allEntries = true),
            @CacheEvict(value = CacheConstants.DASHBOARD, allEntries = true),
            @CacheEvict(value = CacheConstants.SALES, allEntries = true),
            @CacheEvict(value = CacheConstants.SALE_SUMMARY, allEntries = true),
            @CacheEvict(value = CacheConstants.BEST_CLIENTS, allEntries = true),
            @CacheEvict(value = CacheConstants.BEST_PRODUCTS, allEntries = true)
    })
    public PurchaseResponseDTO purchase(PurchaseRequestDTO requestDTO, Long authenticatedClientId) {
        // Validamos el cuerpo del request de la venta
        validatePurchaseRequest(requestDTO);

        // Validamos que el cliente que hará la compra es igual al ID del cliente actual autenticado
        if (!requestDTO.clientId().equals(authenticatedClientId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes comprar usando otro cliente");
        }

        // Luego de las validaciones anteriores buscamos el cliente
        UserClient client = clientRepository.findById(authenticatedClientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client not found: " + authenticatedClientId));

        // Validamos que al menos haya una tarjeta activa para realizar compra (tarjeta simulada)
        if (!paymentCardRepository.existsByUserClientIdAndActiveTrue(requestDTO.clientId())) {
            throw new ResponseStatusException(PAYMENT_REQUIRED, "El cliente no tiene una tarjeta activa");
        }

        Map<Long, Integer> requestedQuantities = groupRequestedQuantities(requestDTO.items());
        List<Long> productIds = requestedQuantities.keySet().stream()
                .sorted()
                .toList();

        // Bloquea todos los productos pedidos para evitar ventas concurrentes sobre el mismo stock.
        Map<Long, Product> productsById = productRepository
                .findAllByIdInForUpdate(productIds)
                .stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        if (productsById.size() != requestedQuantities.size()) {
            throw new ResourceNotFoundException("One or more products were not found");
        }

        LocalDateTime now = LocalDateTime.now();
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<SaleDraft> saleDrafts = new ArrayList<>(requestedQuantities.size());
        Set<Long> affectedAdminIds = new LinkedHashSet<>();

        // Valida y descuenta el stock; arma un borrador de venta por producto/admin.
        for (Map.Entry<Long, Integer> entry : requestedQuantities.entrySet()) {
            Product product = productsById.get(entry.getKey());
            int quantity = entry.getValue();

            validateProductForPurchase(product, quantity);

            product.setStock(product.getStock() - quantity);
            BigDecimal subtotal = unitPrice(product).multiply(BigDecimal.valueOf(quantity));

            totalAmount = totalAmount.add(subtotal);
            affectedAdminIds.add(product.getUserAdmin().getId());
            saleDrafts.add(new SaleDraft(product, quantity, subtotal, product.getUserAdmin().getId()));
        }

        // Cupon opcional: aplica descuento solo a los productos del carrito que son del
        // admin dueño del cupon y estan vinculados a el. Se permite carrito multi-vendedor.
        CuponService.CouponResolution coupon = null;
        if (requestDTO.cuponCode() != null && !requestDTO.cuponCode().isBlank()) {
            Map<Long, Long> productOwnerByProductId = saleDrafts.stream()
                    .collect(Collectors.toMap(d -> d.product().getId(), SaleDraft::adminId, (a, b) -> a));
            coupon = cuponService.resolveForCart(
                    requestDTO.cuponCode(),
                    client.getId(),
                    productIds,
                    productOwnerByProductId::get);
        }
        Set<Long> elegibles = coupon == null
                ? Set.of()
                : new HashSet<>(coupon.elegibleProductIds());

        // Crea una venta individual por producto/admin con el descuento proporcional si hay cupon.
        Cupon cuponRef = coupon == null ? null : cuponRepository.getReferenceById(coupon.cuponId());
        List<Sale> sales = new ArrayList<>(saleDrafts.size());
        for (SaleDraft draft : saleDrafts) {
            Sale sale = new Sale();
            sale.setUserClient(client);
            sale.setHora(now);
            sale.setUserAdmin(productOwner(draft));
            boolean eligible = elegibles.contains(draft.product().getId());
            sale.setTotalAmount(eligible
                    ? applyDiscount(draft.subtotal(), coupon)
                    : applyDiscount(draft.subtotal(), null));
            sale.setDiscount(draft.subtotal().subtract(sale.getTotalAmount()));
            sale.setCupon(eligible ? cuponRef : null);
            sales.add(sale);
        }

        // Inserta todas las ventas en un solo batch y asigna los ids generados a cada venta.
        List<Sale> savedSales = saleRepository.saveAll(sales);

        // Crea los items de venta enlazados a las ventas insertadas.
        List<SalesItem> saleItems = new ArrayList<>(saleDrafts.size());
        for (int i = 0; i < saleDrafts.size(); i++) {
            SaleDraft draft = saleDrafts.get(i);
            saleItems.add(buildSaleItem(sales.get(i), client, draft.product(), draft.quantity(), now));
        }
        saleItemRepository.saveAll(saleItems);

        // Canjea el cupon una sola vez por compra y registra el uso del cliente.
        CuponAppliedDTO couponApplied = null;
        if (coupon != null) {
            cuponService.redeem(coupon);

            couponApplied = CuponAppliedDTO.fromEntity(cuponRef);

            CuponUsedByClients usage = new CuponUsedByClients();
            usage.setClientUser(client);
            usage.setSale(savedSales.getFirst());
            usage.setCupon(cuponRef);
            usage.setCreatedAt(now);
            cuponService.registerUsage(usage);
        }

        List<PurchaseItemResponseDTO> responseItems = saleItems.stream()
                .map(this::toPurchaseItemResponse)
                .toList();

        // Limpia las caches de cada admin afectado al final de la compra.
        affectedAdminIds.forEach(this::evictAdminCaches);
        // Refresca las caches de producto: el stock cambió con la compra.
        productService.refreshCachesAfterStockChange(productsById.values());

        // Devuelve todos los ids de ventas creadas para que el front conozca las ventas internas.
        List<Long> saleIds = savedSales.stream()
                .map(Sale::getId)
                .toList();

        BigDecimal finalTotal = sales.stream()
                .map(Sale::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Notificaciones (venta nueva, stock bajo, cliente nuevo): se crean solo si esta compra hace commit.
        List<com.apiproject.events.PurchaseCompletedEvent.Line> soldLines = new ArrayList<>(saleDrafts.size());
        for (int i = 0; i < saleDrafts.size(); i++) {
            SaleDraft draft = saleDrafts.get(i);
            soldLines.add(new com.apiproject.events.PurchaseCompletedEvent.Line(
                    draft.adminId(), draft.product().getId(), draft.product().getName(),
                    draft.quantity(), draft.product().getStock(), sales.get(i).getTotalAmount()));
        }
        eventPublisher.publishEvent(new com.apiproject.events.PurchaseCompletedEvent(
                client.getId(), client.getFullName(), false, now, soldLines));

        // Retornamos la venta
        return new PurchaseResponseDTO(
                saleIds.getFirst(),
                saleIds,
                requestDTO.clientId(),
                coupon == null ? null : requestDTO.cuponCode(),
                couponApplied,
                totalAmount,
                totalAmount.subtract(finalTotal),
                finalTotal,
                now,
                responseItems);
    }

    private com.apiproject.entities.admin.UserAdmin productOwner(SaleDraft draft) {
        return draft.product().getUserAdmin();
    }

    private BigDecimal applyDiscount(BigDecimal subtotal, CuponService.CouponResolution coupon) {
        if (coupon == null) {
            return subtotal.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal discount = subtotal.multiply(coupon.discountPercent())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Método de refrescar cache si hay datos ya guardados en esa
     * cache para traer datos nuevos a la memoria
     */
    private void evictAdminCaches(Long adminId) {
        if (adminId == null) return;
        // DASHBOARD usa key userId-from-to (rango de fechas): se limpia completa
        clearIfPresent(CacheConstants.DASHBOARD);
        evictIfPresent(CacheConstants.DASHBOARD_CLIENTS, adminId);
        // SALES ahora usa keys con prefijo y paginación ('sales-'/'dashboard-' + userId + page + size),
        // por eso se limpia la cache completa y no una key puntual.
        clearIfPresent(CacheConstants.SALES);
        evictIfPresent(CacheConstants.CLIENTS, adminId);
    }

    private void clearIfPresent(String cacheName) {
        var cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }

    // Evict caché si ya hay datos almacenados en el cache
    private void evictIfPresent(String cacheName, Long key) {
        var cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.evict(key);
        }
    }

    // Validamos lo que se trajo del request al front end
    private void validatePurchaseRequest(PurchaseRequestDTO requestDTO) {
        if (requestDTO == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        if (requestDTO.clientId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "clientId es obligatorio");
        }
        if (requestDTO.items() == null || requestDTO.items().isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "La compra debe tener al menos un producto");
        }
        if (requestDTO.userId() != null && requestDTO.userId().size() > requestDTO.items().size()) {
            throw new ResponseStatusException(BAD_REQUEST, "¡UPS!, La cantidad de productos agregados a la venta" +
                    " deben de ser igual a la cantidad de dueños del producto");
        }
    }

    private Map<Long, Integer> groupRequestedQuantities(List<PurchaseItemRequestDTO> items) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();

        for (PurchaseItemRequestDTO item : items) {
            if (item == null || item.productId() == null) {
                throw new ResponseStatusException(BAD_REQUEST, "Cada item debe tener productId");
            }
            if (item.quantity() == null || item.quantity() <= 0) {
                throw new ResponseStatusException(BAD_REQUEST, "La cantidad debe ser mayor a cero");
            }
            quantities.merge(item.productId(), item.quantity(), Integer::sum);
        }

        return quantities;
    }

    private void validateProductForPurchase(Product product, Integer quantity) {
        if (!product.isActive()) {
            throw new ResponseStatusException(CONFLICT, "Product is not active: " + product.getId());
        }
        if (product.getUserAdmin() == null) {
            throw new ResponseStatusException(CONFLICT, "Product has no owner: " + product.getId());
        }
        if (product.getStock() == null || product.getStock() < quantity) {
            throw new ResponseStatusException(CONFLICT, "Insufficient stock for product: " + product.getName());
        }
    }

    private SalesItem buildSaleItem(Sale sale, UserClient client, Product product, Integer quantity, LocalDateTime date) {
        SalesItem salesItem = new SalesItem();
        salesItem.setSales(sale);
        salesItem.setUserClient(client);
        salesItem.setProduct(product);
        salesItem.setQuantity(quantity);
        salesItem.setState(Status.COMPLETED);
        salesItem.setDate(date);
        // Precio historico e descuento del item: cada venta tiene un unico item, asi que su
        // parte del cupon es el descuento completo de su venta (suma de items == descuento total).
        salesItem.setUnitPrice(unitPrice(product));
        salesItem.setDiscount(sale.getDiscount());
        return salesItem;
    }

    // Creamos un funcion para armar la repuesta al front end
    private PurchaseItemResponseDTO toPurchaseItemResponse(SalesItem salesItem) {
        BigDecimal unitPrice = salesItem.getUnitPrice();
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(salesItem.getQuantity()));

        return new PurchaseItemResponseDTO(
                salesItem.getProduct().getId(),
                salesItem.getProduct().getName(),
                salesItem.getQuantity(),
                unitPrice,
                subtotal,
                salesItem.getDiscount()
        );
    }

    // Creamos una funcion para cambiar la dimension de almacenamiento de un dato decimal
    private BigDecimal unitPrice(Product product) {
        return product.getPrice();
    }

    private record SaleDraft(
            Product product,
            Integer quantity,
            BigDecimal subtotal,
            Long adminId
    ) {
    }
}
