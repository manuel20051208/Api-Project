package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.ServiceRequestDTO;
import com.apiproject.DTOs.Admin.ServiceResponseDTO;
import com.apiproject.entities.admin.ServiceOffered;
import com.apiproject.events.ProfessionalContentChangedEvent;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.ServiceOfferedRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.professional.ProfessionalProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.RoundingMode;
import java.util.Locale;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;

/**
 * Catalogo de servicios de cada negocio (instalaciones, mantenimientos, etc.). Desde V29 es el mismo
 * catalogo que muestra el perfil profesional del admin, por eso cada cambio avisa para reindexar ese perfil.
 */
@Service
@RequiredArgsConstructor
public class ServiceOfferedService {
    private final ServiceOfferedRepository serviceOfferedRepository;
    private final UserRepository userRepository;
    private final ProfessionalProfileRepository professionalProfiles;
    private final ApplicationEventPublisher events;

    // Crea un servicio del admin autenticado
    @Transactional
    public ServiceResponseDTO create(ServiceRequestDTO request, Long adminId) {
        validateRequest(request);
        ServiceOffered service = new ServiceOffered();
        applyFields(service, request);
        service.setUserAdmin(userRepository.getReferenceById(adminId));
        ServiceResponseDTO saved = ServiceResponseDTO.fromEntity(serviceOfferedRepository.save(service));
        profileChanged(adminId);
        return saved;
    }

    // Los servicios del propio admin, para su pantalla de gestion
    @Transactional(readOnly = true)
    public Page<ServiceResponseDTO> findAllByOwner(Long adminId, Pageable pageable) {
        return serviceOfferedRepository.findAllByOwner(adminId, pageable)
                .map(ServiceResponseDTO::fromEntity);
    }

    /** Catalogo publico de servicios de una tienda (por id del admin). */
    @Transactional(readOnly = true)
    public Page<ServiceResponseDTO> findCatalog(Long ownerId, String search, Pageable pageable) {
        return serviceOfferedRepository.findCatalogByOwner(ownerId, normalizeSearch(search), pageable)
                .map(ServiceResponseDTO::fromEntity);
    }

    // Edita un servicio propio; si ya estaba dado de baja se responde como si no existiera
    @Transactional
    public ServiceResponseDTO update(Long id, ServiceRequestDTO request, Long adminId) {
        validateRequest(request);
        requireOwner(id, adminId);

        ServiceOffered service = serviceOfferedRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + id));
        if (!service.isActive()) throw new ResourceNotFoundException("Service not found: " + id);
        applyFields(service, request);
        ServiceResponseDTO saved = ServiceResponseDTO.fromEntity(serviceOfferedRepository.save(service));
        profileChanged(adminId);
        return saved;
    }

    /**
     * Baja suave (V29): el servicio sale del catalogo y del perfil profesional, pero las contrataciones
     * que lo usaron conservan la referencia.
     */
    @Transactional
    public void delete(Long id, Long adminId) {
        requireOwner(id, adminId);
        serviceOfferedRepository.findById(id).ifPresent(service -> service.setActive(false));
        profileChanged(adminId);
    }

    // ================= Helpers =================

    // Copia los campos del request; si no mandan unidad de precio queda "por trabajo" (JOB)
    private void applyFields(ServiceOffered service, ServiceRequestDTO request) {
        service.setNameOfService(request.nameOfService());
        service.setValueOfService(request.valueOfService().setScale(2, RoundingMode.HALF_UP));
        service.setDescriptionOfService(request.descriptionOfService());
        service.setPriceUnit(request.priceUnit() == null || request.priceUnit().isBlank()
                ? ServiceOffered.UNIT_JOB : request.priceUnit().trim().toUpperCase(Locale.ROOT));
    }

    /** El texto de los servicios entra en el embedding del perfil profesional del admin. */
    private void profileChanged(Long adminId) {
        professionalProfiles.findByAdminId(adminId)
                .ifPresent(profile -> events.publishEvent(new ProfessionalContentChangedEvent(profile.getId())));
    }

    // Validaciones del body: campos obligatorios, largos maximos y unidad de precio valida (400 si algo falla)
    private void validateRequest(ServiceRequestDTO request) {
        if (request == null
                || request.nameOfService() == null || request.nameOfService().isBlank()
                || request.valueOfService() == null || request.valueOfService().signum() <= 0
                || request.descriptionOfService() == null || request.descriptionOfService().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "nameOfService, valueOfService y descriptionOfService son obligatorios");
        }
        if (request.nameOfService().length() > 80 || request.descriptionOfService().length() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Longitud excedida en nameOfService o descriptionOfService");
        }
        if (request.priceUnit() != null && !request.priceUnit().isBlank()
                && !request.priceUnit().trim().toUpperCase(Locale.ROOT).matches("HOUR|JOB|VISIT")) {
            throw new ResponseStatusException(BAD_REQUEST, "priceUnit debe ser HOUR, JOB o VISIT");
        }
    }

    private void requireOwner(Long id, Long adminId) {
        if (!serviceOfferedRepository.existsByIdAndOwner(id, adminId)) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes modificar servicios de otro admin");
        }
    }

    // Texto de busqueda vacio = sin filtro (null), asi la query trae todo el catalogo
    static String normalizeSearch(String search) {
        if (search == null || search.isBlank()) return null;
        return search.trim();
    }
}
