package com.apiproject.services.admin;

import com.apiproject.events.AppEvents;
import org.springframework.context.ApplicationEventPublisher;

import com.apiproject.DTOs.Admin.CouponAssignmentResponseDTO;
import com.apiproject.DTOs.Admin.BasicCouponRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentUpdateRequestDTO;
import com.apiproject.DTOs.Admin.CuponRequestDTO;
import com.apiproject.DTOs.Admin.CuponResponseDTO;
import com.apiproject.DTOs.Admin.SecondHandCuponRequestDTO;
import com.apiproject.DTOs.Admin.SecondHandCuponResponseDTO;
import com.apiproject.DTOs.Admin.ShProductCuponToClientResponseDTO;
import com.apiproject.DTOs.General.CuponValidationResponseDTO;
import com.apiproject.entities.admin.SecondHandCupon;
import com.apiproject.entities.admin.SecondHandProductCuponsApplied;
import com.apiproject.entities.admin.ShCuponUsedByClients;
import com.apiproject.entities.admin.ShProductCuponToAClient;
import com.apiproject.entities.client.UserClient;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.SecondHandCuponRepository;
import com.apiproject.repositories.admin.SecondHandProductCuponRepository;
import com.apiproject.repositories.admin.ShCuponUsedByClientsRepository;
import com.apiproject.repositories.admin.ShProductCuponToAClientRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import com.apiproject.repositories.projection.CouponAssignmentProjection;
import com.apiproject.repositories.projection.CuponAdminProjection;
import com.apiproject.repositories.projection.ShProductCuponAssignmentProjection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static org.springframework.http.HttpStatus.*;

/**
 * Espejo de {@link CuponService} para productos de segunda mano.
 * Misma lógica (CRUD, validación, resolución en compra, asignación a clientes)
 * pero contra las tablas secondhand_cupons / sh_*.
 */
@Service
@RequiredArgsConstructor
public class SecondHandCuponService {
    private final ApplicationEventPublisher eventPublisher;
    private final SecondHandCuponRepository secondHandCuponRepository;
    private final SecondHandProductCuponRepository secondHandProductCuponRepository;
    private final ShCuponUsedByClientsRepository shCuponUsedByClientsRepository;
    private final ShProductCuponToAClientRepository shProductCuponToAClientRepository;
    private final UserRepository userRepository;
    private final ClientRepository clientRepository;
    private final SecondHandProductRepository secondHandProductRepository;

    // ================= CRUD (ADMIN) =================

    /** Crea un cupón SH del admin y lo vincula a sus productos de segunda mano. */
    @Transactional
    public SecondHandCuponResponseDTO create(SecondHandCuponRequestDTO request, Long adminId) {
        validateRequest(request);
        if (secondHandCuponRepository.existsByShCuponCodeIgnoreCase(request.shCuponCode().trim())) {
            throw new ResponseStatusException(CONFLICT, "Ya existe un cupon con el codigo " + request.shCuponCode().trim());
        }
        validateProductsOwned(request.shProductIds(), adminId);

        SecondHandCupon cupon = new SecondHandCupon();
        applyFields(cupon, request);
        cupon.setUserAdmin(userRepository.getReferenceById(adminId)); // dueño = admin autenticado
        SecondHandCupon saved = secondHandCuponRepository.save(cupon);
        replaceProducts(saved, request.shProductIds()); // enlaces N:M cupón <-> producto SH

        // Cupón recién creado => siempre usable inicialmente (active = true)
        return new SecondHandCuponResponseDTO(
                saved.getId(),
                saved.getShCuponCode(),
                saved.getCuponDateLimit(),
                saved.getDiscount(),
                saved.getQuantity(),
                SecondHandCuponResponseDTO.isUsable(saved.getStartDate(), saved.getCuponDateLimit(), saved.getQuantity()),
                adminId,
                secondHandProductCuponRepository.findShProductIdsByCuponId(saved.getId()),
                saved.getStartDate(), saved.isAppliesToAll());
    }

    @Transactional
    public SecondHandCuponResponseDTO createBasic(BasicCouponRequestDTO request, Long adminId) {
        validateBasicRequest(request);
        String code = request.cuponCode().trim();
        if (secondHandCuponRepository.existsByShCuponCodeIgnoreCase(code)) {
            throw new ResponseStatusException(CONFLICT, "Ya existe un cupon con el codigo " + code);
        }
        SecondHandCupon cupon = new SecondHandCupon();
        applyBasicFields(cupon, request, code);
        cupon.setQuantity(null);
        cupon.setAppliesToAll(true);
        cupon.setUserAdmin(userRepository.getReferenceById(adminId));
        return toBasicResponse(secondHandCuponRepository.save(cupon), adminId);
    }

    /** Edita un cupon basico propio (codigo, fechas y %) sin volverlo avanzado; 409 si es avanzado. */
    @Transactional
    public SecondHandCuponResponseDTO updateBasic(Long id, BasicCouponRequestDTO request, Long adminId) {
        validateBasicRequest(request);
        String code = request.cuponCode().trim();
        SecondHandCupon cupon = secondHandCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + id));
        requireOwner(cupon, adminId);
        if (!cupon.isAppliesToAll()) {
            throw new ResponseStatusException(CONFLICT,
                    "Este cupon es avanzado: editalo con PUT /api/sh-cupons/" + id);
        }
        if (secondHandCuponRepository.existsByShCuponCodeIgnoreCaseAndIdNot(code, id)) {
            throw new ResponseStatusException(CONFLICT, "Ya existe un cupon con el codigo " + code);
        }
        applyBasicFields(cupon, request, code);
        return toBasicResponse(cupon, adminId);
    }

    private static void applyBasicFields(SecondHandCupon cupon, BasicCouponRequestDTO request, String code) {
        cupon.setShCuponCode(code);
        cupon.setStartDate(request.startDate());
        cupon.setCuponDateLimit(request.endDate());
        cupon.setDiscount(request.discount().setScale(2, java.math.RoundingMode.HALF_UP));
    }

    private static SecondHandCuponResponseDTO toBasicResponse(SecondHandCupon c, Long adminId) {
        return new SecondHandCuponResponseDTO(c.getId(), c.getShCuponCode(),
                c.getCuponDateLimit(), c.getDiscount(), null,
                SecondHandCuponResponseDTO.isUsable(c.getStartDate(), c.getCuponDateLimit(), null),
                adminId, List.of(), c.getStartDate(), true);
    }

    /** Lista los cupones SH del admin con sus productos aplicados. */
    @Transactional(readOnly = true)
    public List<SecondHandCuponResponseDTO> findAllByOwner(Long adminId) {
        return secondHandCuponRepository.findAllByOwner(adminId).stream()
                .map(projection -> SecondHandCuponResponseDTO.fromProjection(
                        projection,
                        CuponService.parseIds(projection.getAppliedProductIds()))) // parsea el CSV de ids
                .toList();
    }

    /** Actualiza un cupón SH propio (LOCK FOR UPDATE); reemplaza enlaces si vienen shProductIds. */
    @Transactional
    public SecondHandCuponResponseDTO update(Long id, SecondHandCuponRequestDTO request, Long adminId) {
        validateRequest(request);

        SecondHandCupon cupon = secondHandCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + id));
        requireOwner(cupon, adminId);
        if (secondHandCuponRepository.existsByShCuponCodeIgnoreCaseAndIdNot(request.shCuponCode().trim(), id)) {
            throw new ResponseStatusException(CONFLICT, "Ya existe un cupon con el codigo " + request.shCuponCode().trim());
        }

        applyFields(cupon, request);
        if (request.shProductIds() != null) {
            validateProductsOwned(request.shProductIds(), adminId);
            secondHandProductCuponRepository.deleteByCuponId(cupon.getId()); // limpia enlaces viejos
            replaceProducts(cupon, request.shProductIds());                  // y crea los nuevos
            if (!request.shProductIds().isEmpty()) {
                cupon.setAppliesToAll(false);
            }
        }

        // active se recalcula según vigencia y usos (el cupón puede haber expirado)
        return new SecondHandCuponResponseDTO(
                cupon.getId(),
                cupon.getShCuponCode(),
                cupon.getCuponDateLimit(),
                cupon.getDiscount(),
                cupon.getQuantity(),
                SecondHandCuponResponseDTO.isUsable(cupon.getStartDate(), cupon.getCuponDateLimit(), cupon.getQuantity()),
                adminId,
                secondHandProductCuponRepository.findShProductIdsByCuponId(cupon.getId()),
                cupon.getStartDate(), cupon.isAppliesToAll());
    }

    /** Borra el cupón SH junto con sus enlaces (previo chequeo de dueño). */
    @Transactional
    public void delete(Long id, Long adminId) {
        SecondHandCupon cupon = secondHandCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + id));
        requireOwner(cupon, adminId);
        secondHandProductCuponRepository.deleteByCuponId(id); // borra la N:M antes por la FK
        secondHandCuponRepository.delete(cupon);
    }

    // ============ Validación pública (CLIENT) ============

    /** Valida antes de comprar si un cupón SH aplica a un producto SH concreto. */
    @Transactional(readOnly = true)
    public CuponValidationResponseDTO validateForShProduct(String code, Long shProductId) {
        var existing = secondHandCuponRepository.findByCodeIgnoreCase(code);
        if (existing.isPresent() && existing.get().getStartDate() != null
                && existing.get().getStartDate().isAfter(LocalDateTime.now())) {
            return CuponValidationResponseDTO.invalid("El cupon aun no esta vigente");
        }
        return secondHandCuponRepository.findValidForShProduct(code, shProductId, LocalDateTime.now())
                .map(usage -> new CuponValidationResponseDTO(
                        true,
                        "Cupon valido",
                        usage.getDiscount(),
                        usage.getCuponId()))
                .orElseGet(() -> CuponValidationResponseDTO.invalid(
                        "El cupon no existe, esta expirado, agoto sus usos o no aplica a este producto"));
    }

    /**
     * Igual que CuponService.resolveForCart pero para productos de segunda mano.
     * El cupon pertenece a un solo admin y aplica descuento solo a los productos del
     * carrito de ese admin que esten vinculados; se permite carrito multi-vendedor.
     */
    @Transactional
    public CouponResolution resolveForCart(String code, Long clientId, List<Long> shCarritoProductIds,
                                           Function<Long, Long> shProductoOwnerFn) {
        // LOCK por código: evita canjear el mismo cupón dos veces en paralelo
        SecondHandCupon cupon = secondHandCuponRepository.lockByCode(code)
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "El cupon no existe: " + code));

        // 1) Vigencia y usos disponibles
        if (cupon.getCuponDateLimit().isBefore(LocalDateTime.now())) {
            throw new ResponseStatusException(CONFLICT, "El cupon esta expirado");
        }
        if (cupon.getStartDate() != null && cupon.getStartDate().isAfter(LocalDateTime.now())) {
            throw new ResponseStatusException(CONFLICT, "El cupon aun no esta vigente");
        }
        if (cupon.getQuantity() != null && cupon.getQuantity() <= 0) {
            throw new ResponseStatusException(CONFLICT, "El cupon agoto sus usos");
        }

        Long cuponOwnerId = cupon.getUserAdmin().getId();
        Set<Long> linkedProducts = cupon.isAppliesToAll() ? Set.of() : new LinkedHashSet<>(
                secondHandProductCuponRepository.findShProductIdsByCuponId(cupon.getId())); // productos SH vinculados

        // 2) Elegibles = del carrito, los del admin del cupón Y vinculados
        List<Long> elegibles = shCarritoProductIds.stream()
                .filter(id -> cuponOwnerId.equals(shProductoOwnerFn.apply(id)))
                .filter(id -> cupon.isAppliesToAll() || linkedProducts.contains(id))
                .toList();

        if (elegibles.isEmpty()) {
            throw new ResponseStatusException(CONFLICT,
                    "El cupon no aplica a ningun producto del carrito de este vendedor");
        }

        // 3) quantity limita cuántos productos elegibles cubre el cupón por compra
        Integer quantity = cupon.getQuantity();
        if (quantity != null && elegibles.size() > quantity) {
            elegibles = elegibles.subList(0, quantity);
        }

        // 4) Quien puede usarlo (modelo hibrido, igual que CuponService):
        //    - sin asignaciones -> publico: cualquiera con el codigo, 1 uso por cliente.
        //    - con asignaciones -> exclusivo: solo clientes asignados, hasta su usage_limit (NULL = ilimitado).
        long usedByClient = shCuponUsedByClientsRepository.countByCuponIdAndClientId(cupon.getId(), clientId);
        if (shProductCuponToAClientRepository.existsAnyAssignment(cupon.getId())) {
            if (!shProductCuponToAClientRepository.existsAssignment(clientId, cupon.getId())) {
                throw new ResponseStatusException(FORBIDDEN, "Este cupon es exclusivo y no esta asignado a tu cuenta");
            }
            shProductCuponToAClientRepository.findUsageLimitByClientAndCupon(clientId, cupon.getId())
                    .filter(limit -> usedByClient >= limit)
                    .ifPresent(limit -> {
                        throw new ResponseStatusException(CONFLICT, "El cliente agoto sus usos del cupon");
                    });
        } else if (usedByClient >= 1) {
            throw new ResponseStatusException(CONFLICT, "Ya usaste este cupon");
        }

        return new CouponResolution(cupon.getId(), cupon.getDiscount(), cuponOwnerId, elegibles);
    }

    /** Descuenta 1 uso del cupón SH de forma atómica; falla si ya no quedan usos. */
    @Transactional
    public void redeem(CouponResolution resolution) {
        int updatedRows = secondHandCuponRepository.decrementQuantity(resolution.cuponId());
        if (updatedRows == 0) {
            throw new ResponseStatusException(CONFLICT, "El cupon agoto sus usos");
        }
    }

    /**
     * Revierte el canje de un cupon SH por cancelacion TOTAL de la venta (espejo de CuponService.restoreUsage):
     * +1 uso al cupon y deshace el registro de uso del cliente ligado a la venta.
     */
    @Transactional
    public boolean restoreUsage(Long cuponId, Long saleId) {
        var usageOpt = shCuponUsedByClientsRepository.findFirstBySaleId(saleId);
        if (usageOpt.isEmpty()) {
            return false;
        }
        ShCuponUsedByClients usage = usageOpt.get();
        int removedCount = usage.getUsageCount() == null ? 0 : usage.getUsageCount();
        shCuponUsedByClientsRepository.delete(usage);
        for (ShCuponUsedByClients other : shCuponUsedByClientsRepository
                .findByCuponIdAndClientUserId(cuponId, usage.getClientUser().getId())) {
            if (!other.getId().equals(usage.getId()) && other.getUsageCount() != null
                    && other.getUsageCount() > removedCount) {
                other.setUsageCount(other.getUsageCount() - 1);
                shCuponUsedByClientsRepository.save(other);
            }
        }
        secondHandCuponRepository.incrementQuantity(cuponId);
        return true;
    }

    /** Resultado de resolver un cupón SH sobre un carrito. */
    public record CouponResolution(Long cuponId, BigDecimal discountPercent, Long ownerId, List<Long> elegibleProductIds) {
    }

    // ================= Helpers =================

    /** Copia los campos editables del request a la entidad. */
    private void applyFields(SecondHandCupon cupon, SecondHandCuponRequestDTO request) {
        cupon.setShCuponCode(request.shCuponCode().trim());
        cupon.setCuponDateLimit(request.cuponDateLimit());
        cupon.setDiscount(request.discount().setScale(2, java.math.RoundingMode.HALF_UP));
        cupon.setQuantity(request.quantity());
        cupon.setStartDate(request.startDate());
    }

    /** Crea (y guarda) una fila secondhand_product_cupons_applied por cada producto SH, sin duplicados. */
    private void replaceProducts(SecondHandCupon cupon, List<Long> shProductIds) {
        List<SecondHandProductCuponsApplied> links = new ArrayList<>();
        for (Long productId : distinct(shProductIds)) {
            SecondHandProductCuponsApplied link = new SecondHandProductCuponsApplied();
            link.setCupon(cupon);
            link.setProduct(secondHandProductRepository.getReferenceById(productId)); // solo referencia
            links.add(link);
        }
        secondHandProductCuponRepository.saveAll(links);
    }

    /** Valida los campos del request (mismas reglas que CuponService.validateRequest). */
    private void validateRequest(SecondHandCuponRequestDTO request) {
        if (request == null || request.shCuponCode() == null || request.shCuponCode().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "shCuponCode es obligatorio");
        }
        if (request.shCuponCode().length() > 15) {
            throw new ResponseStatusException(BAD_REQUEST, "shCuponCode no puede superar 15 caracteres");
        }
        if (!request.shCuponCode().matches("[A-Za-z0-9]+")) {
            throw new ResponseStatusException(BAD_REQUEST, "shCuponCode solo puede contener letras y numeros");
        }
        if (request.cuponDateLimit() == null || request.cuponDateLimit().isBefore(LocalDateTime.now())) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponDateLimit debe ser una fecha futura");
        }
        if (request.startDate() != null && !request.startDate().isBefore(request.cuponDateLimit())) {
            throw new ResponseStatusException(BAD_REQUEST, "startDate debe ser anterior a cuponDateLimit");
        }
        if (request.discount() == null || request.discount().signum() <= 0 || request.discount().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(BAD_REQUEST, "discount debe estar entre 0 y 100 (porcentaje)");
        }
        if (request.quantity() != null && request.quantity() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "quantity debe ser mayor a cero");
        }
        if (request.shProductIds() == null || request.shProductIds().isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Debe indicar al menos un producto para el cupon");
        }
    }

    private void validateBasicRequest(BasicCouponRequestDTO request) {
        if (request == null || request.cuponCode() == null || request.cuponCode().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponCode es obligatorio");
        }
        if (request.cuponCode().trim().length() > 15) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponCode no puede superar 15 caracteres");
        }
        if (request.startDate() == null || request.endDate() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "startDate y endDate son obligatorias");
        }
        if (!request.endDate().isAfter(LocalDateTime.now()) || !request.endDate().isAfter(request.startDate())) {
            throw new ResponseStatusException(BAD_REQUEST, "endDate debe ser futura y posterior a startDate");
        }
        if (request.discount() == null || request.discount().signum() <= 0
                || request.discount().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(BAD_REQUEST, "discount debe ser mayor a cero y hasta 100");
        }
    }

    /** Verifica que el admin sea dueño de los productos SH antes de crear el cupón. */
    private void validateProductsOwned(List<Long> shProductIds, Long adminId) {
        for (Long productId : distinct(shProductIds)) {
            secondHandProductRepository.findById(productId)
                    .orElseThrow(() -> new ResourceNotFoundException("Second hand product not found: " + productId));
            if (!secondHandProductRepository.existsByIdAndOwner(productId, adminId)) {
                throw new ResponseStatusException(FORBIDDEN, "No puedes crear cupones sobre productos de otro admin");
            }
        }
    }

    /** Verifica que el cupón SH pertenezca al admin. */
    private void requireOwner(SecondHandCupon cupon, Long adminId) {
        Long ownerId = cupon.getUserAdmin() != null ? cupon.getUserAdmin().getId() : null;
        if (ownerId == null || !ownerId.equals(adminId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes modificar cupones de otro admin");
        }
    }

    /** Devuelve la lista sin duplicados (null-safe). */
    private static LinkedHashSet<Long> distinct(List<Long> ids) {
        return ids == null ? new LinkedHashSet<>() : new LinkedHashSet<>(ids);
    }

    /** Persiste el uso de un cupón SH hecho durante una compra (lo invoca ShSaleService).
     * Incrementa el contador: filtra por id del cupón + id del cliente + admin dueño,
     * toma el último valor acumulado y le suma 1. */
    public void registerUsage(ShCuponUsedByClients usage) {
        Long cuponId = usage.getCupon().getId();
        Long clientId = usage.getClientUser().getId();
        Long adminId = usage.getCupon().getUserAdmin() != null ? usage.getCupon().getUserAdmin().getId() : null;
        long used = shCuponUsedByClientsRepository.usageCountByCuponAndClient(cuponId, clientId, adminId);
        usage.setUsageCount(Math.toIntExact(used + 1));
        shCuponUsedByClientsRepository.save(usage);
    }

    // ================= Asignación de cupones SH a clientes =================

    /**
     * Asigna un cupón SH a clientes (todos o una lista).
     * Genera cupón x producto SH x cliente en sh_product_cupo_to_a_client.
     */
    @Transactional
    public List<ShProductCuponToClientResponseDTO> assignToClients(CuponAssignmentRequestDTO request, Long adminId) {
        if (request.cuponId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponId es obligatorio");
        }
        if (request.usageLimit() == null || request.usageLimit() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "usageLimit es obligatorio y debe ser mayor a cero");
        }
        SecondHandCupon cupon = secondHandCuponRepository.lockById(request.cuponId()) // LOCK contra duplicados
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + request.cuponId()));
        requireOwner(cupon, adminId);
        if (cupon.isAppliesToAll()) {
            throw new ResponseStatusException(CONFLICT,
                    "Un cupon basico es publico: para asignarlo a clientes conviertelo en avanzado eligiendo productos");
        }
        // El limite por cliente no puede superar los usos definidos al crear el cupon
        CouponUsageLimitValidator.validate(cupon.getQuantity(), request.usageLimit());

        // El cupón debe tener productos SH vinculados para asignarlo
        List<Long> productIds = secondHandProductCuponRepository.findShProductIdsByCuponId(cupon.getId());
        if (productIds.isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "El cupon no tiene productos asociados");
        }

        // Destinatarios: todos los clientes o la lista indicada
        List<Long> targetClientIds;
        if (request.assignToAll()) {
            targetClientIds = clientRepository.findAll().stream()
                    .map(UserClient::getId)
                    .toList();
        } else if (request.clientIds() != null && !request.clientIds().isEmpty()) {
            targetClientIds = request.clientIds();
        } else {
            throw new ResponseStatusException(BAD_REQUEST, "Debe indicar clientIds o assignToAll=true");
        }

        // Producto cruzado: cada cliente recibe una fila por cada producto SH del cupón
        List<ShProductCuponToAClient> assignments = new ArrayList<>();
        for (Long clientId : targetClientIds) {
            UserClient client = clientRepository.getReferenceById(clientId);
            for (Long productId : productIds) {
                SecondHandProduct product = secondHandProductRepository.getReferenceById(productId);
                ShProductCuponToAClient assignment = new ShProductCuponToAClient();
                assignment.setClient(client);
                assignment.setCupon(cupon);
                assignment.setProduct(product);
                assignment.setUsageLimit(request.usageLimit());
                assignments.add(assignment);
            }
        }
        shProductCuponToAClientRepository.saveAll(assignments);
        publishAssigned(cupon, adminId, targetClientIds);
        return findAllAssignmentsByAdmin(adminId); // estado completo tras asignar
    }

    /** Todas las asignaciones SH del admin. */
    @Transactional(readOnly = true)
    public List<ShProductCuponToClientResponseDTO> findAllAssignmentsByAdmin(Long adminId) {
        return shProductCuponToAClientRepository.findAllByAdmin(adminId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Asignaciones SH del admin hacia un cliente concreto. */
    @Transactional(readOnly = true)
    public List<ShProductCuponToClientResponseDTO> findAssignmentsByClient(Long adminId, Long clientId) {
        return shProductCuponToAClientRepository.findByAdminAndClient(adminId, clientId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Cupones SH asignados al cliente autenticado (para la app del cliente). */
    @Transactional(readOnly = true)
    public List<ShProductCuponToClientResponseDTO> findMyAssignments(Long clientId) {
        return shProductCuponToAClientRepository.findAllByClient(clientId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Asignaciones SH de un cupón concreto del admin. */
    @Transactional(readOnly = true)
    public List<ShProductCuponToClientResponseDTO> findAssignmentsByCupon(Long adminId, Long cuponId) {
        return shProductCuponToAClientRepository.findByAdminAndCupon(adminId, cuponId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Asignaciones SH de un cupón con uso (usageLimit + usedCount) para el diálogo "Clientes" del admin. */
    @Transactional(readOnly = true)
    public List<CouponAssignmentResponseDTO> findAssignmentsWithUsageByCupon(Long adminId, Long cuponId) {
        return shProductCuponToAClientRepository.findAssignmentsWithUsageByAdminAndCupon(adminId, cuponId).stream()
                .map(this::toCouponAssignmentDto)
                .toList();
    }

    /** Elimina una asignación SH puntual (validando dueño del cupón). */
    @Transactional
    public void removeAssignment(Long assignmentId, Long adminId) {
        ShProductCuponToAClient assignment = shProductCuponToAClientRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId));
        requireOwner(assignment.getCupon(), adminId);
        shProductCuponToAClientRepository.deleteById(assignmentId);
    }

    /** Elimina todas las asignaciones de un cupón SH (validando dueño). */
    @Transactional
    public void removeAllByCupon(Long cuponId, Long adminId) {
        SecondHandCupon cupon = secondHandCuponRepository.lockById(cuponId)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + cuponId));
        requireOwner(cupon, adminId);
        shProductCuponToAClientRepository.deleteByCuponId(cuponId);
    }

    /** Edita el limite de usos de una asignación SH puntual (por cliente). */
    @Transactional
    public ShProductCuponToClientResponseDTO updateAssignment(Long assignmentId, CuponAssignmentUpdateRequestDTO request, Long adminId) {
        validateUsageLimit(request);
        ShProductCuponToAClient assignment = shProductCuponToAClientRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId));
        requireOwner(assignment.getCupon(), adminId);
        CouponUsageLimitValidator.validate(assignment.getCupon().getQuantity(), request.usageLimit());
        assignment.setUsageLimit(request.usageLimit());
        shProductCuponToAClientRepository.save(assignment);
        return toAssignmentDto(shProductCuponToAClientRepository.findByAdminAndClientAndShProduct(
                        adminId, assignment.getClient().getId(), assignment.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId)));
    }

    /** Edita el limite de usos de todas las asignaciones de un cupón SH (a todos los clientes). */
    @Transactional
    public List<ShProductCuponToClientResponseDTO> updateAllByCupon(Long cuponId, CuponAssignmentUpdateRequestDTO request, Long adminId) {
        validateUsageLimit(request);
        SecondHandCupon cupon = secondHandCuponRepository.lockById(cuponId)
                .orElseThrow(() -> new ResourceNotFoundException("Second hand cupon not found: " + cuponId));
        requireOwner(cupon, adminId);
        CouponUsageLimitValidator.validate(cupon.getQuantity(), request.usageLimit());
        shProductCuponToAClientRepository.updateUsageLimitByCupon(cuponId, request.usageLimit());
        return findAssignmentsByCupon(adminId, cuponId);
    }

    /** Valida el usageLimit de un request de actualizacion de asignaciones. */
    private void validateUsageLimit(CuponAssignmentUpdateRequestDTO request) {
        if (request == null || request.usageLimit() == null || request.usageLimit() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "usageLimit es obligatorio y debe ser mayor a cero");
        }
    }

    /** Proyección -> DTO de una asignación SH (sin casteo manual). */
    private ShProductCuponToClientResponseDTO toAssignmentDto(ShProductCuponAssignmentProjection p) {
        return new ShProductCuponToClientResponseDTO(
                p.getId(),
                p.getClientId(),
                p.getClientName(),
                p.getClientEmail(),
                p.getShCuponsId(),
                p.getShCuponCode(),
                p.getDiscount(),
                p.getCuponDateLimit(),
                p.getShProductId(),
                p.getProductName(),
                p.getUsageLimit()
        );
    }

    /** Proyección con uso -> DTO del diálogo "Clientes" SH (usageLimit nullable, usedCount siempre numérico). */
    private CouponAssignmentResponseDTO toCouponAssignmentDto(CouponAssignmentProjection p) {
        return new CouponAssignmentResponseDTO(
                p.getId(),
                p.getClientName(),
                p.getClientEmail(),
                p.getUsageLimit(),
                p.getUsedCount(),
                p.getUsageLimit() == null ? null : Math.max(0, p.getUsageLimit() - p.getUsedCount().intValue()),
                p.getProductName()
        );
    }

    /** Aviso al cliente (notificacion + correo) despues del commit. */
    private void publishAssigned(SecondHandCupon cupon, Long adminId, List<Long> clientIds) {
        if (clientIds.isEmpty()) {
            return;
        }
        eventPublisher.publishEvent(new AppEvents.CouponAssigned(adminId,
                cupon.getUserAdmin() == null ? null : cupon.getUserAdmin().getBusinessName(),
                "segunda mano", cupon.getShCuponCode(), cupon.getDiscount(), cupon.getCuponDateLimit(), List.copyOf(clientIds)));
    }
}
