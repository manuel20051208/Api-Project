package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.BasicCouponRequestDTO;
import com.apiproject.DTOs.Admin.CouponAssignmentResponseDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentUpdateRequestDTO;
import com.apiproject.DTOs.Admin.CuponSendRequestDTO;
import com.apiproject.DTOs.Admin.ServiceCuponRequestDTO;
import com.apiproject.DTOs.Admin.ServiceCuponResponseDTO;
import com.apiproject.DTOs.Admin.ServiceCuponToClientResponseDTO;
import com.apiproject.DTOs.General.CuponValidationResponseDTO;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.admin.ServiceCupon;
import com.apiproject.entities.admin.ServiceCuponToAClient;
import com.apiproject.entities.admin.ServiceCuponUsedByClients;
import com.apiproject.entities.admin.ServiceOffered;
import com.apiproject.entities.client.UserClient;
import com.apiproject.events.AppEvents;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.ServiceCuponRepository;
import com.apiproject.repositories.admin.ServiceCuponToAClientRepository;
import com.apiproject.repositories.admin.ServiceCuponUsedByClientsRepository;
import com.apiproject.repositories.admin.ServiceOfferedRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.projection.CouponAssignmentProjection;
import com.apiproject.repositories.projection.ServiceCuponAssignmentProjection;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.http.HttpStatus.*;

/**
 * Lógica de cupones de servicios ofrecidos por una tienda.
 * A diferencia de los cupones de producto, estos aplican al conjunto de servicios
 * del admin (sin vínculo por producto individual) y se asignan a clientes igual que el resto.
 */
@Service
@RequiredArgsConstructor
public class ServiceCuponService {
    private final ApplicationEventPublisher eventPublisher;
    private final ServiceCuponRepository serviceCuponRepository;
    private final ServiceCuponToAClientRepository serviceCuponToAClientRepository;
    private final ServiceCuponUsedByClientsRepository serviceCuponUsedByClientsRepository;
    private final ServiceOfferedRepository serviceOfferedRepository;
    private final UserRepository userRepository;
    private final ClientRepository clientRepository;

    /** Bloquea el cupon durante toda la contratacion para serializar sus usos. */
    @Transactional
    public HireCouponResolution resolveForHire(String code, Long clientId, Long ownerId, Long serviceId) {
        ServiceCupon cupon = serviceCuponRepository.lockByCodeAndOwner(code.trim(), ownerId)
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "El cupon no existe para este profesional"));
        LocalDateTime now = LocalDateTime.now();
        if (cupon.getStartDate() != null && cupon.getStartDate().isAfter(now))
            throw new ResponseStatusException(CONFLICT, "El cupon aun no esta vigente");
        if (cupon.getCuponDateLimit().isBefore(now))
            throw new ResponseStatusException(CONFLICT, "El cupon esta expirado");
        if (cupon.getQuantity() != null && cupon.getQuantity() <= 0)
            throw new ResponseStatusException(CONFLICT, "El cupon agoto sus usos");
        requireClientCanUse(cupon, clientId, serviceId);
        return new HireCouponResolution(cupon.getId(), cupon.getDiscount(), clientId);
    }

    /** Reglas por cliente (modelo hibrido + servicio). Las comparten el canje al contratar y el validate. */
    private void requireClientCanUse(ServiceCupon cupon, Long clientId, Long serviceId) {
        long used = serviceCuponUsedByClientsRepository.countByCuponIdAndClientId(cupon.getId(), clientId);
        if (serviceCuponToAClientRepository.existsAnyAssignment(cupon.getId())) {
            if (serviceId != null && !serviceCuponToAClientRepository.appliesToService(cupon.getId(), serviceId))
                throw new ResponseStatusException(CONFLICT, "El cupon no aplica a este servicio");
            if (!serviceCuponToAClientRepository.existsAssignmentForHire(cupon.getId(), clientId, serviceId))
                throw new ResponseStatusException(FORBIDDEN, "Este cupon es exclusivo y no esta asignado a tu cuenta");
            Integer limit = serviceCuponToAClientRepository.usageLimitForHire(cupon.getId(), clientId, serviceId);
            if (limit != null && used >= limit)
                throw new ResponseStatusException(CONFLICT, "El cliente agoto sus usos del cupon");
        } else if (used >= 1) {
            throw new ResponseStatusException(CONFLICT, "Ya usaste este cupon");
        }
    }

    public record HireCouponResolution(Long cuponId, BigDecimal discountPercent, Long clientId) {}

    /** Registra una fila por contratacion para permitir devolver solo su uso. */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConstants.CUPONS, allEntries = true),
            @CacheEvict(value = CacheConstants.CUPON_ASSIGNMENTS, allEntries = true),
            @CacheEvict(value = CacheConstants.CLIENT_CUPONS, allEntries = true)
    })
    public void redeemForHire(HireCouponResolution resolution, Long hireId) {
        if (serviceCuponRepository.decrementQuantity(resolution.cuponId()) == 0)
            throw new ResponseStatusException(CONFLICT, "El cupon agoto sus usos");
        ServiceCuponUsedByClients usage = new ServiceCuponUsedByClients();
        usage.setClientUser(clientRepository.getReferenceById(resolution.clientId()));
        usage.setServiceCupon(serviceCuponRepository.getReferenceById(resolution.cuponId()));
        usage.setHireId(hireId);
        usage.setUsageCount(Math.toIntExact(serviceCuponUsedByClientsRepository.countByCuponIdAndClientId(
                resolution.cuponId(), resolution.clientId()) + 1));
        usage.setCreatedAt(LocalDateTime.now());
        serviceCuponUsedByClientsRepository.save(usage);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConstants.CUPONS, allEntries = true),
            @CacheEvict(value = CacheConstants.CUPON_ASSIGNMENTS, allEntries = true),
            @CacheEvict(value = CacheConstants.CLIENT_CUPONS, allEntries = true)
    })
    public void restoreForHire(Long cuponId, Long hireId) {
        // La contratacion ya esta bloqueada por quien llama; no se devuelve dos veces.
        serviceCuponUsedByClientsRepository.findByCuponIdAndHireId(cuponId, hireId).ifPresent(usage -> {
            serviceCuponUsedByClientsRepository.delete(usage);
            serviceCuponUsedByClientsRepository.flush();
            serviceCuponRepository.incrementQuantity(cuponId);
        });
    }

    // ================= CRUD (ADMIN) =================

    /** Crea un cupón de servicio para el admin autenticado. */
    @Transactional
    public ServiceCuponResponseDTO create(ServiceCuponRequestDTO request, Long adminId) {
        validateRequest(request);
        requireUniqueCode(request.serviceCuponCode(), adminId, null);
        ServiceCupon cupon = new ServiceCupon();
        applyFields(cupon, request);
        cupon.setUserAdmin(userRepository.getReferenceById(adminId)); // dueño = admin autenticado
        return ServiceCuponResponseDTO.fromEntity(serviceCuponRepository.save(cupon), adminId);
    }

    @Transactional
    public ServiceCuponResponseDTO createBasic(BasicCouponRequestDTO request, Long adminId) {
        String code = validateBasicRequest(request);
        requireUniqueCode(code, adminId, null);
        ServiceCupon cupon = new ServiceCupon();
        applyBasicFields(cupon, request, code);
        cupon.setQuantity(null);
        cupon.setAppliesToAll(true);
        cupon.setUserAdmin(userRepository.getReferenceById(adminId));
        return ServiceCuponResponseDTO.fromEntity(serviceCuponRepository.save(cupon), adminId);
    }

    /** Edita un cupon basico propio (codigo, fechas y %) sin volverlo avanzado; 409 si es avanzado. */
    @Transactional
    public ServiceCuponResponseDTO updateBasic(Long id, BasicCouponRequestDTO request, Long adminId) {
        String code = validateBasicRequest(request);
        ServiceCupon cupon = serviceCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + id));
        requireOwner(cupon, adminId);
        if (!cupon.isAppliesToAll()) {
            throw new ResponseStatusException(CONFLICT,
                    "Este cupon es avanzado: editalo con PUT /api/services-cupons/" + id);
        }
        requireUniqueCode(code, adminId, id);
        applyBasicFields(cupon, request, code);
        return ServiceCuponResponseDTO.fromEntity(cupon, adminId);
    }

    private static String validateBasicRequest(BasicCouponRequestDTO request) {
        if (request == null || request.cuponCode() == null || request.cuponCode().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponCode es obligatorio");
        }
        String code = request.cuponCode().trim();
        if (code.length() > 15) {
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
        return code;
    }

    private static void applyBasicFields(ServiceCupon cupon, BasicCouponRequestDTO request, String code) {
        cupon.setServiceCuponCode(code);
        cupon.setStartDate(request.startDate());
        cupon.setCuponDateLimit(request.endDate());
        cupon.setDiscount(request.discount().setScale(2, RoundingMode.HALF_UP));
    }

    /** Lista los cupones de servicio del admin. */
    @Transactional(readOnly = true)
    public List<ServiceCuponResponseDTO> findAllByOwner(Long adminId) {
        return serviceCuponRepository.findAllByOwner(adminId).stream()
                .map(ServiceCuponResponseDTO::fromProjection)
                .toList();
    }

    /** Actualiza un cupón de servicio propio (LOCK FOR UPDATE). */
    @Transactional
    public ServiceCuponResponseDTO update(Long id, ServiceCuponRequestDTO request, Long adminId) {
        validateRequest(request);

        ServiceCupon cupon = serviceCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + id));
        requireOwner(cupon, adminId); // solo el dueño lo edita
        requireUniqueCode(request.serviceCuponCode(), adminId, id);
        applyFields(cupon, request);
        cupon.setAppliesToAll(false); // editar por el avanzado lo vuelve avanzado (asignable)

        return ServiceCuponResponseDTO.fromEntity(cupon, adminId);
    }

    /** Borra un cupón de servicio propio (validando dueño). No tiene N:M que limpiar. */
    @Transactional
    public void delete(Long id, Long adminId) {
        ServiceCupon cupon = serviceCuponRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + id));
        requireOwner(cupon, adminId);
        serviceCuponRepository.delete(cupon);
    }

    /** Valida un cupon de servicio contra los servicios de un admin (para el front antes de contratar). */
    @Transactional(readOnly = true)
    public CuponValidationResponseDTO validateForOwner(String code, Long ownerId) {
        return validateForOwner(code, ownerId, null, null);
    }

    /**
     * Si quien consulta es un CLIENT (clientId != null) aplica tambien las reglas por cliente del canje
     * (publico ya usado, exclusivo no asignado o agotado, servicio), asi el front no muestra un descuento
     * que luego el POST de contratar rechaza.
     */
    @Transactional(readOnly = true)
    public CuponValidationResponseDTO validateForOwner(String code, Long ownerId, Long clientId, Long serviceId) {
        CuponValidationResponseDTO base = validateForOwnerBase(code, ownerId);
        if (!base.valid() || clientId == null) return base;
        ServiceCupon cupon = serviceCuponRepository.findById(base.cuponId()).orElse(null);
        if (cupon == null) return CuponValidationResponseDTO.invalid("El cupon no existe, esta expirado o agoto sus usos");
        try {
            requireClientCanUse(cupon, clientId, serviceId);
        } catch (ResponseStatusException ex) {
            return CuponValidationResponseDTO.invalid(ex.getReason());
        }
        return base;
    }

    private CuponValidationResponseDTO validateForOwnerBase(String code, Long ownerId) {
        var candidate = serviceCuponRepository.findByCodeAndOwner(code, ownerId);
        if (candidate.isPresent() && candidate.get().getStartDate() != null
                && candidate.get().getStartDate().isAfter(LocalDateTime.now())) {
            return CuponValidationResponseDTO.invalid("El cupon aun no esta vigente");
        }
        return serviceCuponRepository.findValidForOwner(code, ownerId, LocalDateTime.now())
                .map(usage -> new CuponValidationResponseDTO(
                        true,
                        "Cupon valido",
                        usage.getDiscount(),
                        usage.getCuponId()))
                .orElseGet(() -> CuponValidationResponseDTO.invalid(
                        "El cupon no existe, esta expirado o agoto sus usos"));
    }

    // ================= Helpers =================

    /** Copia los campos editables del request a la entidad. */
    private void applyFields(ServiceCupon cupon, ServiceCuponRequestDTO request) {
        cupon.setServiceCuponCode(request.serviceCuponCode().trim());
        cupon.setCuponDateLimit(request.cuponDateLimit());
        cupon.setDiscount(request.discount().setScale(2, RoundingMode.HALF_UP));
        cupon.setQuantity(request.quantity());
        cupon.setStartDate(request.startDate());
    }

    /** Valida los campos del request: código no vacío (<=15), fecha futura, descuento 1-100, usos > 0. */
    private void validateRequest(ServiceCuponRequestDTO request) {
        if (request == null || request.serviceCuponCode() == null || request.serviceCuponCode().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "serviceCuponCode es obligatorio");
        }
        if (request.serviceCuponCode().length() > 15) {
            throw new ResponseStatusException(BAD_REQUEST, "serviceCuponCode no puede superar 15 caracteres");
        }
        if (!request.serviceCuponCode().matches("[A-Za-z0-9]+")) {
            throw new ResponseStatusException(BAD_REQUEST, "serviceCuponCode solo puede contener letras y numeros");
        }
        if (request.cuponDateLimit() == null || request.cuponDateLimit().isBefore(LocalDateTime.now())) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponDateLimit debe ser una fecha futura");
        }
        if (request.discount() == null || request.discount().signum() <= 0 || request.discount().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(BAD_REQUEST, "discount debe estar entre 0 y 100 (porcentaje)");
        }
        if (request.quantity() != null && request.quantity() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "quantity debe ser mayor a cero");
        }
        if (request.startDate() != null && !request.startDate().isBefore(request.cuponDateLimit())) {
            throw new ResponseStatusException(BAD_REQUEST, "startDate debe ser anterior a cuponDateLimit");
        }
    }

    private void requireUniqueCode(String code, Long adminId, Long excludeId) {
        boolean exists = excludeId == null
                ? serviceCuponRepository.existsCodeForOwner(code.trim(), adminId)
                : serviceCuponRepository.existsCodeForOwnerExceptId(code.trim(), adminId, excludeId);
        if (exists) {
            throw new ResponseStatusException(CONFLICT, "Ya existe un cupon con ese codigo en esta tienda");
        }
    }

    private void requireAdvanced(ServiceCupon cupon) {
        if (cupon.isAppliesToAll()) {
            throw new ResponseStatusException(CONFLICT,
                    "Un cupon basico es publico: para asignarlo a clientes conviertelo en avanzado editandolo con PUT /api/services-cupons/" + cupon.getId());
        }
    }

    /** Verifica que el cupón de servicio pertenezca al admin. */
    private void requireOwner(ServiceCupon cupon, Long adminId) {
        Long ownerId = cupon.getUserAdmin() != null ? cupon.getUserAdmin().getId() : null;
        if (ownerId == null || !ownerId.equals(adminId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes modificar cupones de otro admin");
        }
    }

    // ================= Asignación de cupones de servicio a clientes =================

    /**
     * Asigna un cupón de servicio a clientes (todos o una lista).
     * Aquí el cupón se cruza con los servicios del admin: cada cliente recibe una
     * fila por cada servicio ofrecido por esa tienda.
     */
    @Transactional
    public List<ServiceCuponToClientResponseDTO> assignToClients(CuponAssignmentRequestDTO request, Long adminId) {
        if (request.cuponId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "cuponId es obligatorio");
        }
        if (request.usageLimit() == null || request.usageLimit() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "usageLimit es obligatorio y debe ser mayor a cero");
        }
        ServiceCupon cupon = serviceCuponRepository.lockById(request.cuponId()) // LOCK contra duplicados
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + request.cuponId()));
        requireOwner(cupon, adminId);
        requireAdvanced(cupon);
        // El limite por cliente no puede superar los usos definidos al crear el cupon
        CouponUsageLimitValidator.validate(cupon.getQuantity(), request.usageLimit());

        // Los servicios objetivo son los del propio admin (no hay vínculo por producto)
        List<ServiceOffered> services = serviceOfferedRepository.findAll().stream()
                .filter(s -> s.getUserAdmin() != null && s.getUserAdmin().getId().equals(adminId))
                .toList();
        if (services.isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "El admin no tiene servicios ofrecidos");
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

        // Producto cruzado: cada cliente recibe una fila por cada servicio de la tienda
        List<ServiceCuponToAClient> assignments = new ArrayList<>();
        for (Long clientId : targetClientIds) {
            UserClient client = clientRepository.getReferenceById(clientId);
            for (ServiceOffered service : services) {
                ServiceCuponToAClient assignment = new ServiceCuponToAClient();
                assignment.setClient(client);
                assignment.setServiceCupon(cupon);
                assignment.setService(service);
                assignment.setUsageLimit(request.usageLimit());
                assignments.add(assignment);
            }
        }
        serviceCuponToAClientRepository.saveAll(assignments);
        publishAssigned(cupon, adminId, targetClientIds);
        return findAllAssignmentsByAdmin(adminId); // estado completo tras asignar
    }

    /** Todas las asignaciones de cupones de servicio del admin. */
    @Transactional(readOnly = true)
    public List<ServiceCuponToClientResponseDTO> findAllAssignmentsByAdmin(Long adminId) {
        return serviceCuponToAClientRepository.findAllByAdmin(adminId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Asignaciones del admin hacia un cliente concreto. */
    @Transactional(readOnly = true)
    public List<ServiceCuponToClientResponseDTO> findAssignmentsByClient(Long adminId, Long clientId) {
        return serviceCuponToAClientRepository.findByAdminAndClient(adminId, clientId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Cupones de servicio asignados al cliente autenticado (para la app del cliente). */
    @Transactional(readOnly = true)
    public List<ServiceCuponToClientResponseDTO> findMyAssignments(Long clientId) {
        return serviceCuponToAClientRepository.findAllByClient(clientId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /**
     * Botón "enviar cupón": el admin manda un cupón de servicio ya creado a un cliente
     * concreto. Crea la asignación cupón x servicio x cliente solo para ese cliente y
     * evita duplicados reutilizando las filas existentes de ese mismo cupón.
     */
    @Transactional
    public List<ServiceCuponToClientResponseDTO> sendToClient(CuponSendRequestDTO requestDTO, Long adminId) {
        if (requestDTO == null || requestDTO.clientId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cliente es obligatorio para enviar el cupon");
        }
        if (requestDTO.cuponId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cupon es obligatorio para enviarlo");
        }
        if (requestDTO.usageLimit() == null || requestDTO.usageLimit() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "usageLimit es obligatorio y debe ser mayor a cero");
        }

        ServiceCupon cupon = serviceCuponRepository.lockById(requestDTO.cuponId())
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + requestDTO.cuponId()));
        requireOwner(cupon, adminId);
        requireAdvanced(cupon);
        // El limite por cliente no puede superar los usos definidos al crear el cupon
        CouponUsageLimitValidator.validate(cupon.getQuantity(), requestDTO.usageLimit());

        // Los servicios objetivo son los del propio admin (no hay vínculo por producto)
        List<ServiceOffered> services = serviceOfferedRepository.findAll().stream()
                .filter(s -> s.getUserAdmin() != null && s.getUserAdmin().getId().equals(adminId))
                .toList();
        if (services.isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "El admin no tiene servicios ofrecidos");
        }

        UserClient client = clientRepository.getReferenceById(requestDTO.clientId());

        // Servicios que ya tienen este cupón asignado para el cliente (evita duplicados)
        List<Long> assignedServiceIds = serviceCuponToAClientRepository
                .findByAdminAndClient(adminId, client.getId()).stream()
                .filter(p -> p.getServiceCuponId().equals(cupon.getId()))
                .map(ServiceCuponAssignmentProjection::getServiceId)
                .toList();

        for (ServiceOffered service : services) {
            if (assignedServiceIds.contains(service.getId())) {
                continue;
            }
            ServiceCuponToAClient assignment = new ServiceCuponToAClient();
            assignment.setClient(client);
            assignment.setServiceCupon(cupon);
            assignment.setService(service);
            assignment.setUsageLimit(requestDTO.usageLimit());
            serviceCuponToAClientRepository.save(assignment);
        }

        publishAssigned(cupon, adminId, List.of(client.getId()));
        return serviceCuponToAClientRepository.findByAdminAndClient(adminId, client.getId()).stream()
                .filter(p -> p.getServiceCuponId().equals(cupon.getId()))
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Asignaciones de un cupón de servicio concreto del admin. */
    @Transactional(readOnly = true)
    public List<ServiceCuponToClientResponseDTO> findAssignmentsByCupon(Long adminId, Long cuponId) {
        return serviceCuponToAClientRepository.findByAdminAndCupon(adminId, cuponId).stream()
                .map(this::toAssignmentDto)
                .toList();
    }

    /** Elimina una asignación puntual (validando dueño del cupón). */
    @Transactional
    public void removeAssignment(Long assignmentId, Long adminId) {
        ServiceCuponToAClient assignment = serviceCuponToAClientRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId));
        requireOwner(assignment.getServiceCupon(), adminId);
        serviceCuponToAClientRepository.deleteById(assignmentId);
    }

    /** Elimina todas las asignaciones de un cupón de servicio (validando dueño). */
    @Transactional
    public void removeAllByCupon(Long cuponId, Long adminId) {
        ServiceCupon cupon = serviceCuponRepository.lockById(cuponId)
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + cuponId));
        requireOwner(cupon, adminId);
        serviceCuponToAClientRepository.deleteByCuponId(cuponId);
    }

    /** Edita el limite de usos de una asignación de servicio puntual (por cliente). */
    @Transactional
    public ServiceCuponToClientResponseDTO updateAssignment(Long assignmentId, CuponAssignmentUpdateRequestDTO request, Long adminId) {
        validateUsageLimit(request);
        ServiceCuponToAClient assignment = serviceCuponToAClientRepository.findById(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId));
        requireOwner(assignment.getServiceCupon(), adminId);
        CouponUsageLimitValidator.validate(assignment.getServiceCupon().getQuantity(), request.usageLimit());
        assignment.setUsageLimit(request.usageLimit());
        serviceCuponToAClientRepository.save(assignment);
        return toAssignmentDto(serviceCuponToAClientRepository.findByAdminAndClientAndService(
                        adminId, assignment.getClient().getId(), assignment.getService().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found: " + assignmentId)));
    }

    /** Edita el limite de usos de todas las asignaciones de un cupón de servicio (a todos los clientes). */
    @Transactional
    public List<ServiceCuponToClientResponseDTO> updateAllByCupon(Long cuponId, CuponAssignmentUpdateRequestDTO request, Long adminId) {
        validateUsageLimit(request);
        ServiceCupon cupon = serviceCuponRepository.lockById(cuponId)
                .orElseThrow(() -> new ResourceNotFoundException("Service cupon not found: " + cuponId));
        requireOwner(cupon, adminId);
        CouponUsageLimitValidator.validate(cupon.getQuantity(), request.usageLimit());
        serviceCuponToAClientRepository.updateUsageLimitByCupon(cuponId, request.usageLimit());
        return findAssignmentsByCupon(adminId, cuponId);
    }

    /** Valida el usageLimit de un request de actualizacion de asignaciones. */
    private void validateUsageLimit(CuponAssignmentUpdateRequestDTO request) {
        if (request == null || request.usageLimit() == null || request.usageLimit() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "usageLimit es obligatorio y debe ser mayor a cero");
        }
    }

    /** Proyección -> DTO de una asignación de servicio (sin casteo manual). */
    private ServiceCuponToClientResponseDTO toAssignmentDto(ServiceCuponAssignmentProjection p) {
        return new ServiceCuponToClientResponseDTO(
                p.getId(),
                p.getClientId(),
                p.getClientName(),
                p.getClientEmail(),
                p.getServiceCuponId(),
                p.getServiceCuponCode(),
                p.getDiscount(),
                p.getCuponDateLimit(),
                p.getServiceId(),
                p.getServiceName(),
                p.getUsageLimit()
        );
    }

    /** Asignaciones de un cupón de servicio con uso (usageLimit + usedCount) para el diálogo "Clientes" del admin. */
    @Transactional(readOnly = true)
    public List<CouponAssignmentResponseDTO> findAssignmentsWithUsageByCupon(Long adminId, Long cuponId) {
        return serviceCuponToAClientRepository.findAssignmentsWithUsageByAdminAndCupon(adminId, cuponId).stream()
                .map(this::toCouponAssignmentDto)
                .toList();
    }

    /** Proyección con uso -> DTO del diálogo "Clientes" de servicios (usageLimit nullable, usedCount siempre numérico). */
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

    /** Persiste un uso real de un cupón de servicio (espejo de normal/SH).
     * Incrementa el contador: filtra por id del cupón + id del cliente + admin dueño. */
    public void registerUsage(ServiceCuponUsedByClients usage) {
        Long cuponId = usage.getServiceCupon().getId();
        Long clientId = usage.getClientUser().getId();
        Long adminId = usage.getServiceCupon().getUserAdmin() != null ? usage.getServiceCupon().getUserAdmin().getId() : null;
        long used = serviceCuponUsedByClientsRepository.usageCountByCuponAndClient(cuponId, clientId, adminId);
        usage.setUsageCount(Math.toIntExact(used + 1));
        serviceCuponUsedByClientsRepository.save(usage);
    }

    /** Aviso al cliente (notificacion + correo) despues del commit. */
    private void publishAssigned(ServiceCupon cupon, Long adminId, List<Long> clientIds) {
        if (clientIds.isEmpty()) {
            return;
        }
        eventPublisher.publishEvent(new AppEvents.CouponAssigned(adminId,
                cupon.getUserAdmin() == null ? null : cupon.getUserAdmin().getBusinessName(),
                "servicio", cupon.getServiceCuponCode(), cupon.getDiscount(), cupon.getCuponDateLimit(), List.copyOf(clientIds)));
    }
}
