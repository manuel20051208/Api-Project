package com.apiproject.services.professional;

import com.apiproject.DTOs.Admin.BusinessModulesRequestDTO;
import com.apiproject.DTOs.Admin.UpdateStoreLocationRequestDTO;
import com.apiproject.DTOs.Professional.*;
import com.apiproject.entities.admin.ServiceOffered;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.professional.*;
import com.apiproject.events.AppEvents;
import com.apiproject.events.ProfessionalContentChangedEvent;
import com.apiproject.repositories.admin.ServiceOfferedRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.professional.*;
import com.apiproject.services.admin.UserService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

/**
 * Perfil profesional del ADMIN (V29). La cuenta del negocio pone foto, telefono, direccion y ubicacion;
 * el perfil solo agrega lo propio del oficio (titular, rubro, habilidades, tarifa, radio). Los servicios son
 * el mismo catalogo services_offered de /api/services.
 */
@Service
@RequiredArgsConstructor
public class ProfessionalProfileService {
    private static final int MAX_ACTIVE_SERVICES = 20;

    private final ProfessionalProfileRepository profiles;
    private final ServiceOfferedRepository services;
    private final UserRepository users;
    private final UserService userService;
    private final ProfessionalTrustService trust;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    // Traemos el perfil del admin para que pueda editar sus servicios.
    public ProfessionalProfileDTO mine(Long adminId) {
        return dto(requireMine(adminId));
    }

    @Transactional(readOnly = true)
    // Mostramos el perfil activo que veran los clientes.
    public ProfessionalProfileDTO publicProfile(Long id) {
        return dto(profiles.findByIdAndActiveTrue(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado")));
    }

    /** Crea o actualiza el perfil y deja activo el modulo SERVICIOS del negocio. */
    @Transactional
    public UpsertResult upsert(Long adminId, ProfessionalProfileRequestDTO request) {
        UserAdmin admin = requireAdmin(adminId);
        applyLocation(admin, request);

        Optional<ProfessionalProfile> current = profiles.findByAdminId(adminId);
        ProfessionalProfile profile = current.orElseGet(ProfessionalProfile::new);
        if (current.isEmpty()) profile.setAdminId(adminId);
        profile.setDisplayName(StringUtils.hasText(request.displayName()) ? request.displayName().trim() : null);
        profile.setHeadline(request.headline().trim());
        profile.setBio(request.bio());
        profile.setCategory(request.category().trim().toUpperCase(Locale.ROOT));
        Map<String, String> unique = new LinkedHashMap<>();
        if (request.skills() != null) for (String skill : request.skills()) {
            // skills se guarda separado por comas: una coma dentro de una habilidad la partiria en dos
            String trimmed = skill.replace(',', ' ').trim().replaceAll("\\s+", " ");
            if (trimmed.isEmpty()) continue;
            unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
        }
        profile.setSkills(unique.isEmpty() ? null : String.join(",", unique.values()));
        if (profile.getSkills() != null && profile.getSkills().length() > 500)
            throw new ResponseStatusException(BAD_REQUEST, "Las habilidades exceden 500 caracteres");
        profile.setYearsExperience(request.yearsExperience() == null ? null : request.yearsExperience().shortValue());
        profile.setHourlyRate(request.hourlyRate());
        profile.setServiceRadiusKm(request.serviceRadiusKm() == null ? BigDecimal.TEN : request.serviceRadiusKm());
        profile.setAvailable(request.available() == null || request.available());
        profile.setActive(true);
        profile.setUpdatedAt(LocalDateTime.now());
        profile = profiles.saveAndFlush(profile);
        // Hibernate no lee automaticamente el DEFAULT de created_at al insertar.
        entityManager.refresh(profile);
        if (!admin.isServicesEnabled()) {
            userService.updateBusinessModules(adminId, new BusinessModulesRequestDTO(admin.isStoreEnabled(), true));
        }
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return new UpsertResult(dto(profile), current.isEmpty());
    }

    /** DELETE /me = apagar el modulo SERVICIOS (el perfil queda inactivo, no se borra). */
    @Transactional
    public void deactivate(Long adminId) {
        requireMine(adminId);
        UserAdmin admin = requireAdmin(adminId);
        if (!admin.isStoreEnabled())
            throw new ResponseStatusException(CONFLICT, "Tu negocio quedaria sin modulos: activa la tienda antes de apagar los servicios");
        userService.updateBusinessModules(adminId, new BusinessModulesRequestDTO(true, false));
    }

    /** Sin servicios el perfil sale de las busquedas; al volver a activarlos reaparece. */
    @EventListener
    public void onBusinessModulesChanged(AppEvents.BusinessModulesChanged event) {
        profiles.findByAdminId(event.adminId()).ifPresent(profile -> {
            if (profile.isActive() == event.servicesEnabled()) return;
            profile.setActive(event.servicesEnabled());
            profile.setUpdatedAt(LocalDateTime.now());
            events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        });
    }

    /** La foto del perfil es la de la cuenta del admin (misma subida a Cloudinary que /api/user/upload-profile). */
    @Transactional
    public ProfessionalProfileDTO uploadPhoto(Long adminId, MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "No se puede cargar un archivo vacio");
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/"))
            throw new ResponseStatusException(BAD_REQUEST, "Solo se permiten archivos de imagen");
        ProfessionalProfile profile = requireActiveMine(adminId);
        try {
            userService.subirFotoPerfil(adminId, file);
        } catch (IOException ex) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "No se pudo subir la foto", ex);
        }
        return dto(profile);
    }

    @Transactional
    // Agregamos un servicio al catalogo del profesional.
    public ProfessionalOfferingDTO createOffering(Long adminId, ProfessionalOfferingRequestDTO request) {
        ProfessionalProfile profile = requireActiveMine(adminId);
        checkLimit(adminId);
        ServiceOffered service = new ServiceOffered();
        service.setUserAdmin(users.getReferenceById(adminId));
        fill(service, request);
        service = services.saveAndFlush(service);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return offeringDto(service);
    }

    @Transactional
    // Editamos solo un servicio que pertenece a este admin.
    public ProfessionalOfferingDTO updateOffering(Long adminId, Long id, ProfessionalOfferingRequestDTO request) {
        ProfessionalProfile profile = requireActiveMine(adminId);
        ServiceOffered service = requireOwnedService(adminId, id);
        if (!service.isActive()) checkLimit(adminId);
        fill(service, request);
        service.setActive(true);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return offeringDto(service);
    }

    @Transactional
    // Damos de baja el servicio sin borrar las contrataciones anteriores.
    public void deactivateOffering(Long adminId, Long id) {
        ProfessionalProfile profile = requireActiveMine(adminId);
        requireOwnedService(adminId, id).setActive(false);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
    }

    // Exigimos que el admin tenga perfil antes de operar sus servicios.
    public ProfessionalProfile requireMine(Long adminId) {
        return profiles.findByAdminId(adminId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "No tienes perfil profesional"));
    }

    // Exigimos un perfil activo para las operaciones que deben estar visibles.
    public ProfessionalProfile requireActiveMine(Long adminId) {
        ProfessionalProfile profile = requireMine(adminId);
        if (!profile.isActive()) throw new ResponseStatusException(NOT_FOUND, "No tienes perfil profesional activo");
        return profile;
    }

    /** Ubicacion del negocio: la del request (si llega) o la que ya tiene el admin. */
    private void applyLocation(UserAdmin admin, ProfessionalProfileRequestDTO request) {
        if ((request.latitude() == null) != (request.longitude() == null))
            throw new ResponseStatusException(BAD_REQUEST, "Envia latitud y longitud juntas");
        if (request.latitude() != null) {
            String address = request.address() != null ? request.address() : admin.getStoreAddress();
            userService.updateLocation(admin.getId(), new UpdateStoreLocationRequestDTO(
                    request.latitude().doubleValue(), request.longitude().doubleValue(), address));
        } else if (admin.getLatitude() == null || admin.getLongitude() == null) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Tu negocio no tiene ubicacion: envia latitude y longitude o configurala en PUT /api/user/location");
        }
    }

    private UserAdmin requireAdmin(Long adminId) {
        return users.findById(adminId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Usuario no encontrado"));
    }

    private ServiceOffered requireOwnedService(Long adminId, Long id) {
        return services.findByIdAndUserAdminId(id, adminId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Servicio no encontrado"));
    }

    private void checkLimit(Long adminId) {
        if (services.countByUserAdminIdAndActiveTrue(adminId) >= MAX_ACTIVE_SERVICES)
            throw new ResponseStatusException(CONFLICT, "Maximo " + MAX_ACTIVE_SERVICES + " servicios activos");
    }

    private void fill(ServiceOffered service, ProfessionalOfferingRequestDTO request) {
        service.setNameOfService(request.title().trim());
        service.setDescriptionOfService(request.description());
        service.setValueOfService(request.priceFrom().setScale(2, RoundingMode.HALF_UP));
        service.setPriceUnit(request.priceUnit() == null ? ServiceOffered.UNIT_JOB : request.priceUnit());
    }

    static ProfessionalOfferingDTO offeringDto(ServiceOffered service) {
        return new ProfessionalOfferingDTO(service.getId(), service.getNameOfService(), service.getDescriptionOfService(),
                service.getValueOfService(), service.getPriceUnit());
    }

    private ProfessionalProfileDTO dto(ProfessionalProfile p) {
        UserAdmin admin = requireAdmin(p.getAdminId());
        List<String> skills = p.getSkills() == null || p.getSkills().isBlank() ? List.of() : Arrays.asList(p.getSkills().split(","));
        return new ProfessionalProfileDTO(p.getId(), p.getAdminId(), displayName(p, admin), p.getHeadline(), p.getBio(), p.getCategory(), skills,
                p.getYearsExperience() == null ? null : p.getYearsExperience().intValue(), p.getHourlyRate(), admin.getProfilePhotoUrl(),
                admin.getPhone() == null ? null : String.valueOf(admin.getPhone()), admin.getStoreAddress(), admin.getLatitude(),
                admin.getLongitude(), p.getServiceRadiusKm(), p.isAvailable(), p.isActive(), p.getCreatedAt(),
                services.findByUserAdminIdAndActiveTrueOrderByIdAsc(p.getAdminId()).stream().map(ProfessionalProfileService::offeringDto).toList(),
                trust.forProfile(p));
    }

    /** Nombre visible: el propio del perfil, si no el del negocio, si no el del admin. */
    static String displayName(ProfessionalProfile p, UserAdmin admin) {
        if (StringUtils.hasText(p.getDisplayName())) return p.getDisplayName();
        if (StringUtils.hasText(admin.getBusinessName())) return admin.getBusinessName();
        return admin.getFullName();
    }

    // Devolvemos el perfil junto con si lo acabamos de crear, para responder 201 o 200.
    public record UpsertResult(ProfessionalProfileDTO profile, boolean created) {}
}
