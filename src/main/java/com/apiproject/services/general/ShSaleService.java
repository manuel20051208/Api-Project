package com.apiproject.services.general;

import com.apiproject.DTOs.General.*;
import com.apiproject.entities.admin.SecondHandCupon;
import com.apiproject.entities.admin.ShCuponUsedByClients;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.client.UserClient;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.entities.general.ShSale;
import com.apiproject.entities.general.ShSalesItem;
import com.apiproject.enums.Status;
import com.apiproject.events.PurchaseCompletedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.SecondHandCuponRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.client.PaymentCardRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import com.apiproject.repositories.general.ShSaleItemRepository;
import com.apiproject.repositories.general.ShSaleRepository;
import com.apiproject.repositories.projection.ShSaleHistoryProjection;
import com.apiproject.services.admin.SecondHandCuponService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

/**
 * Compras de productos de segunda mano y su historial. Sigue las mismas reglas que la compra normal
 * (SaleService): tarjeta activa, bloqueo del stock, cupon opcional y una venta por producto.
 */
@Service
@RequiredArgsConstructor
public class ShSaleService {
    private final SecondHandProductRepository secondHandProductRepository;
    private final ShSaleRepository shSaleRepository;
    private final ShSaleItemRepository shSaleItemRepository;
    private final ClientRepository clientRepository;
    private final PaymentCardRepository paymentCardRepository;
    private final SecondHandCuponService secondHandCuponService;
    private final SecondHandCuponRepository secondHandCuponRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final SalesCacheInvalidator salesCacheInvalidator;

    // Registra la compra del cliente autenticado; si algo falla en el camino no se guarda nada (una sola transaccion)
    @Transactional
    public ShPurchaseResponseDTO purchase(ShPurchaseRequestDTO requestDTO, Long authenticatedClientId) {
        validatePurchaseRequest(requestDTO, authenticatedClientId);

        UserClient client = clientRepository.findById(authenticatedClientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client not found: " + authenticatedClientId));

        // Regla igual a la compra normal: se requiere tarjeta simulada activa.
        if (!paymentCardRepository.existsByUserClientIdAndActiveTrue(requestDTO.clientId())) {
            throw new ResponseStatusException(PAYMENT_REQUIRED, "El cliente no tiene una tarjeta activa");
        }

        // Juntamos cantidades si el mismo producto viene repetido y ordenamos los ids para bloquear siempre en el mismo orden
        Map<Long, Integer> requestedQuantities = groupRequestedQuantities(requestDTO.items());
        List<Long> productIds = requestedQuantities.keySet().stream().sorted().toList();

        // Bloquea los productos pedidos para evitar ventas concurrentes sobre el mismo stock.
        Map<Long, SecondHandProduct> productsById = secondHandProductRepository.findAllByIdInForUpdate(productIds)
                .stream()
                .collect(Collectors.toMap(SecondHandProduct::getId, Function.identity()));

        if (productsById.size() != requestedQuantities.size()) {
            throw new ResourceNotFoundException("One or more second hand products were not found");
        }

        LocalDateTime now = LocalDateTime.now();
        BigDecimal originalTotal = BigDecimal.ZERO;
        List<ShSaleDraft> saleDrafts = new ArrayList<>(requestedQuantities.size());
        Set<Long> affectedAdminIds = new LinkedHashSet<>();

        // Valida y descuenta stock; arma un borrador de venta por producto.
        for (Map.Entry<Long, Integer> entry : requestedQuantities.entrySet()) {
            SecondHandProduct product = productsById.get(entry.getKey());
            int quantity = entry.getValue();

            validateProductForPurchase(product, quantity);

            product.setStock(product.getStock() - quantity);
            BigDecimal subtotal = unitPrice(product).multiply(BigDecimal.valueOf(quantity));

            originalTotal = originalTotal.add(subtotal);
            affectedAdminIds.add(product.getUserAdmin().getId());
            saleDrafts.add(new ShSaleDraft(product, quantity, subtotal, product.getUserAdmin()));
        }

        // El cupon opcional aplica descuento solo a los productos del carrito del admin dueño
        // del cupon que esten vinculados; se permite carrito multi-vendedor.
        SecondHandCuponService.CouponResolution coupon = null;
        if (requestDTO.cuponCode() != null && !requestDTO.cuponCode().isBlank()) {
            Map<Long, Long> ownerByProductId = saleDrafts.stream()
                    .collect(Collectors.toMap(d -> d.product().getId(),
                            d -> d.owner() == null ? null : d.owner().getId(), (a, b) -> a));
            coupon = secondHandCuponService.resolveForCart(
                    requestDTO.cuponCode(), client.getId(), productIds, ownerByProductId::get);
        }
        Set<Long> elegibles = coupon == null
                ? Set.of()
                : new HashSet<>(coupon.elegibleProductIds());

        // Crea una venta individual por producto con el descuento proporcional si hay cupon.
        SecondHandCupon cuponRef = coupon == null ? null : secondHandCuponRepository.getReferenceById(coupon.cuponId());
        List<ShSale> sales = new ArrayList<>(saleDrafts.size());
        for (ShSaleDraft draft : saleDrafts) {
            ShSale sale = new ShSale();
            sale.setUserClient(client);
            sale.setHora(now);
            sale.setUserAdmin(draft.owner());
            boolean eligible = elegibles.contains(draft.product().getId());
            sale.setTotalAmount(eligible
                    ? applyDiscount(draft.subtotal(), coupon)
                    : applyDiscount(draft.subtotal(), null));
            sale.setDiscount(draft.subtotal().subtract(sale.getTotalAmount()));
            sale.setCupon(eligible ? cuponRef : null);
            sales.add(sale);
        }

        // Guardamos las ventas de una y despues sus items, ya con los ids generados
        List<ShSale> savedSales = shSaleRepository.saveAll(sales);

        List<ShSalesItem> saleItems = new ArrayList<>(saleDrafts.size());
        for (int i = 0; i < saleDrafts.size(); i++) {
            ShSaleDraft draft = saleDrafts.get(i);
            saleItems.add(buildSaleItem(savedSales.get(i), client, draft.product(), draft.quantity(), now));
        }
        shSaleItemRepository.saveAll(saleItems);

        // Canjea el cupon una sola vez por compra y registra el uso del cliente.
        if (coupon != null) {
            secondHandCuponService.redeem(coupon);

            ShCuponUsedByClients usage = new ShCuponUsedByClients();
            usage.setClientUser(client);
            usage.setSale(savedSales.getFirst());
            usage.setCupon(cuponRef);
            usage.setCreatedAt(now);
            secondHandCuponService.registerUsage(usage);
        }

        // Armamos el detalle de lo que se compro para la respuesta
        List<ShPurchaseItemResponseDTO> responseItems = saleItems.stream()
                .map(item -> new ShPurchaseItemResponseDTO(
                        item.getShProduct().getId(),
                        item.getShProduct().getName(),
                        item.getQuantity(),
                        item.getUnitPrice(),
                        item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())),
                        item.getDiscount()))
                .toList();

        List<Long> saleIds = savedSales.stream().map(ShSale::getId).toList();

        // Notificaciones (venta nueva, stock bajo, cliente nuevo): se crean solo si esta compra hace commit.
        List<PurchaseCompletedEvent.Line> soldLines = new ArrayList<>(saleDrafts.size());
        for (int i = 0; i < saleDrafts.size(); i++) {
            ShSaleDraft draft = saleDrafts.get(i);
            soldLines.add(new PurchaseCompletedEvent.Line(
                    draft.owner().getId(), draft.product().getId(), draft.product().getName(),
                    draft.quantity(), draft.product().getStock(), sales.get(i).getTotalAmount()));
        }
        // El historial del cliente incluye segunda mano (V16): caches de ventas tras el commit.
        salesCacheInvalidator.clearSalesCachesAfterCommit();

        eventPublisher.publishEvent(new PurchaseCompletedEvent(
                client.getId(), client.getFullName(), true, now, soldLines));
        // Total final = suma de cada venta ya con su descuento; la diferencia con el original es lo que se ahorro
        BigDecimal totalAmount = sales.stream()
                .map(ShSale::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discountApplied = originalTotal.subtract(totalAmount).setScale(2, RoundingMode.HALF_UP);

        return new ShPurchaseResponseDTO(
                saleIds,
                requestDTO.clientId(),
                coupon == null ? null : requestDTO.cuponCode(),
                originalTotal,
                discountApplied,
                totalAmount,
                now,
                responseItems
        );
    }

    /** Historial de compras segunda mano del cliente autenticado. */
    @Transactional(readOnly = true)
    public Page<ShSaleHistoryProjection> clientHistory(
            Long authenticatedClientId, Pageable pageable) {
        return shSaleItemRepository.findClientHistory(authenticatedClientId, pageable);
    }

    /** Historial de ventas segunda mano para un admin (opcionalmente filtrado por cliente). */
    @Transactional(readOnly = true)
    public Page<ShSaleHistoryProjection> adminHistory(
            Long adminId, Long clientId, Pageable pageable) {
        return shSaleItemRepository.findAdminHistory(adminId, clientId, pageable);
    }

    // ================= Helpers =================

    // Validaciones del body antes de tocar la BD (400/403)
    private void validatePurchaseRequest(ShPurchaseRequestDTO requestDTO, Long authenticatedClientId) {
        if (requestDTO == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        // El null va antes del equals: si no, un body sin clientId daba NPE (500) en vez de 400.
        if (requestDTO.clientId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "clientId es obligatorio");
        }
        if (!requestDTO.clientId().equals(authenticatedClientId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes comprar usando otro cliente");
        }
        if (requestDTO.items() == null || requestDTO.items().isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "La compra debe tener al menos un producto");
        }
    }

    // Suma las cantidades por producto y valida que cada item traiga id y cantidad positiva
    private Map<Long, Integer> groupRequestedQuantities(List<ShPurchaseItemRequestDTO> items) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        for (ShPurchaseItemRequestDTO item : items) {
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

    // El producto debe estar activo, tener dueño y alcanzar el stock (409 si no)
    private void validateProductForPurchase(SecondHandProduct product, Integer quantity) {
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

    private ShSalesItem buildSaleItem(ShSale sale, UserClient client, SecondHandProduct product,
                                      Integer quantity, LocalDateTime date) {
        ShSalesItem item = new ShSalesItem();
        item.setShSale(sale);
        item.setUserClient(client);
        item.setShProduct(product);
        item.setQuantity(quantity);
        item.setState(Status.COMPLETED);
        item.setDate(date);
        // Precio historico y parte del cupon (una venta = un item, descuento completo de la venta).
        item.setUnitPrice(unitPrice(product));
        item.setDiscount(sale.getDiscount());
        return item;
    }

    // Aplica el porcentaje del cupon redondeando a 2 decimales; sin cupon solo redondea
    private BigDecimal applyDiscount(BigDecimal subtotal, SecondHandCuponService.CouponResolution coupon) {
        if (coupon == null) {
            return subtotal.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal discount = subtotal.multiply(coupon.discountPercent())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal unitPrice(SecondHandProduct product) {
        return product.getPrice();
    }

    // Borrador de cada venta mientras armamos la compra (antes de guardarla)
    private record ShSaleDraft(
            SecondHandProduct product,
            Integer quantity,
            BigDecimal subtotal,
            UserAdmin owner
    ) {
    }
}
