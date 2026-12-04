package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.entities.professional.*;
import com.apiproject.events.ProfessionalContentChangedEvent;
import com.apiproject.repositories.professional.*;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class ProfessionalProfileService {
    private final ProfessionalProfileRepository profiles;
    private final ProfessionalOfferingRepository offerings;
    private final ProfessionalTrustService trust;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;
    private final Cloudinary cloudinary;

    @Transactional(readOnly = true)
    public ProfessionalProfileDTO mine(Long clientId) {
        return dto(requireMine(clientId));
    }

    @Transactional(readOnly = true)
    public ProfessionalProfileDTO publicProfile(Long id) {
        return dto(profiles.findByIdAndActiveTrue(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado")));
    }

    @Transactional
    public UpsertResult upsert(Long clientId, ProfessionalProfileRequestDTO request) {
        Optional<ProfessionalProfile> current = profiles.findByClientId(clientId);
        ProfessionalProfile profile = current.orElseGet(ProfessionalProfile::new);
        if (current.isEmpty()) profile.setClientId(clientId);
        profile.setDisplayName(request.displayName().trim());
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
        // null = conservar la foto actual (p. ej. la subida por PATCH /me/photo); "" la quita
        if (request.photo() != null) profile.setPhoto(request.photo().isBlank() ? null : request.photo().trim());
        profile.setPhone(request.phone());
        profile.setAddress(request.address());
        profile.setLatitude(request.latitude());
        profile.setLongitude(request.longitude());
        profile.setServiceRadiusKm(request.serviceRadiusKm() == null ? BigDecimal.TEN : request.serviceRadiusKm());
        profile.setAvailable(request.available() == null || request.available());
        profile.setActive(true);
        profile.setUpdatedAt(LocalDateTime.now());
        profile = profiles.saveAndFlush(profile);
        // Hibernate no lee automaticamente el DEFAULT de created_at al insertar.
        entityManager.refresh(profile);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return new UpsertResult(dto(profile), current.isEmpty());
    }

    /** Sube la foto a Cloudinary, la guarda en el perfil y borra la anterior si tambien era de Cloudinary. */
    @Transactional
    public ProfessionalProfileDTO uploadPhoto(Long clientId, MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "No se puede cargar un archivo vacio");
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/"))
            throw new ResponseStatusException(BAD_REQUEST, "Solo se permiten archivos de imagen");
        ProfessionalProfile profile = requireActiveMine(clientId);
        Map<?, ?> upload;
        try {
            upload = cloudinary.uploader().upload(file.getBytes(), ObjectUtils.asMap("folder", "profesionales/perfiles"));
        } catch (IOException ex) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "No se pudo subir la foto", ex);
        }
        String oldPhoto = profile.getPhoto();
        profile.setPhoto((String) upload.get("secure_url"));
        profile.setUpdatedAt(LocalDateTime.now());
        profiles.saveAndFlush(profile);
        deleteCloudinaryPhoto(oldPhoto);
        return dto(profile);
    }

    /** Solo borra fotos alojadas en Cloudinary (las URLs externas, como las de demo, no se tocan). */
    private void deleteCloudinaryPhoto(String url) {
        if (!StringUtils.hasText(url)) return;
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            int marker = path == null ? -1 : path.indexOf("/upload/");
            if (uri.getHost() == null || !uri.getHost().endsWith("cloudinary.com") || marker < 0) return;
            String publicPath = path.substring(marker + "/upload/".length());
            String[] parts = publicPath.split("/", 2);
            if (parts.length == 2 && parts[0].matches("v\\d+")) publicPath = parts[1];
            cloudinary.uploader().destroy(StringUtils.stripFilenameExtension(publicPath), ObjectUtils.emptyMap());
        } catch (IOException | IllegalArgumentException ignored) {
            // limpiar la foto vieja no debe tumbar una subida que ya funciono
        }
    }

    @Transactional
    public void deactivate(Long clientId) {
        ProfessionalProfile profile = requireMine(clientId);
        profile.setActive(false);
        profile.setUpdatedAt(LocalDateTime.now());
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
    }

    @Transactional
    public ProfessionalOfferingDTO createOffering(Long clientId, ProfessionalOfferingRequestDTO request) {
        ProfessionalProfile profile = requireActiveMine(clientId);
        checkLimit(profile.getId());
        ProfessionalOffering offering = new ProfessionalOffering();
        offering.setProfileId(profile.getId());
        fill(offering, request);
        offering = offerings.saveAndFlush(offering);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return offeringDto(offering);
    }

    @Transactional
    public ProfessionalOfferingDTO updateOffering(Long clientId, Long id, ProfessionalOfferingRequestDTO request) {
        ProfessionalProfile profile = requireActiveMine(clientId);
        ProfessionalOffering offering = requireOwnedOffering(profile.getId(), id);
        if (!offering.isActive()) checkLimit(profile.getId());
        fill(offering, request);
        offering.setActive(true);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
        return offeringDto(offering);
    }

    @Transactional
    public void deactivateOffering(Long clientId, Long id) {
        ProfessionalProfile profile = requireActiveMine(clientId);
        ProfessionalOffering offering = requireOwnedOffering(profile.getId(), id);
        offering.setActive(false);
        events.publishEvent(new ProfessionalContentChangedEvent(profile.getId()));
    }

    public ProfessionalProfile requireMine(Long clientId) {
        return profiles.findByClientId(clientId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "No tienes perfil profesional"));
    }

    public ProfessionalProfile requireActiveMine(Long clientId) {
        ProfessionalProfile profile = requireMine(clientId);
        if (!profile.isActive()) throw new ResponseStatusException(NOT_FOUND, "No tienes perfil profesional activo");
        return profile;
    }

    private ProfessionalOffering requireOwnedOffering(Long profileId, Long id) {
        return offerings.findByIdAndProfileId(id, profileId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Servicio no encontrado"));
    }

    private void checkLimit(Long profileId) {
        if (offerings.countByProfileIdAndActiveTrue(profileId) >= 20) throw new ResponseStatusException(CONFLICT, "Maximo 20 servicios activos");
    }

    private void fill(ProfessionalOffering offering, ProfessionalOfferingRequestDTO request) {
        offering.setTitle(request.title().trim());
        offering.setDescription(request.description());
        offering.setPriceFrom(request.priceFrom());
        offering.setPriceUnit(request.priceUnit() == null ? ProfessionalOffering.UNIT_JOB : request.priceUnit());
    }

    private ProfessionalOfferingDTO offeringDto(ProfessionalOffering offering) {
        return new ProfessionalOfferingDTO(offering.getId(), offering.getTitle(), offering.getDescription(), offering.getPriceFrom(), offering.getPriceUnit());
    }

    private ProfessionalProfileDTO dto(ProfessionalProfile p) {
        List<String> skills = p.getSkills() == null || p.getSkills().isBlank() ? List.of() : Arrays.asList(p.getSkills().split(","));
        return new ProfessionalProfileDTO(p.getId(), p.getClientId(), p.getDisplayName(), p.getHeadline(), p.getBio(), p.getCategory(), skills,
                p.getYearsExperience() == null ? null : p.getYearsExperience().intValue(), p.getHourlyRate(), p.getPhoto(), p.getPhone(),
                p.getAddress(), p.getLatitude(), p.getLongitude(), p.getServiceRadiusKm(), p.isAvailable(), p.isActive(), p.getCreatedAt(),
                offerings.findByProfileIdAndActiveTrueOrderByIdAsc(p.getId()).stream().map(this::offeringDto).toList(), trust.forProfile(p));
    }

    public record UpsertResult(ProfessionalProfileDTO profile, boolean created) {}
}
