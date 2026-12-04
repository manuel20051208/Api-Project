package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.entities.professional.*;
import com.apiproject.enums.HireStatus;
import com.apiproject.repositories.professional.*;
import lombok.RequiredArgsConstructor;
import com.apiproject.config.CacheConstants;
import com.apiproject.events.AppEvents;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class ServiceHireService {
    private final ServiceHireRepository hires;
    private final ServiceHireReviewRepository reviews;
    private final ProfessionalProfileRepository profiles;
    private final ProfessionalOfferingRepository offerings;
    private final ProfessionalProfileService profileService;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    @Transactional
    public HireDTO create(Long clientId, Long profileId, HireRequestDTO request) {
        ProfessionalProfile profile = profiles.findByIdAndActiveTrue(profileId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado"));
        if (!profile.isAvailable()) throw new ResponseStatusException(CONFLICT, "El profesional no esta recibiendo trabajos");
        if (profile.getClientId().equals(clientId)) throw new ResponseStatusException(BAD_REQUEST, "No puedes contratarte a ti mismo");
        if (request.professionalServiceId() != null) {
            ProfessionalOffering offering = offerings.findByIdAndProfileId(request.professionalServiceId(), profileId)
                    .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Servicio invalido"));
            if (!offering.isActive()) throw new ResponseStatusException(BAD_REQUEST, "Servicio inactivo");
        }
        if (request.scheduledFor() != null && !request.scheduledFor().isAfter(LocalDateTime.now()))
            throw new ResponseStatusException(BAD_REQUEST, "La fecha debe estar en el futuro");
        if ((request.latitude() == null) != (request.longitude() == null))
            throw new ResponseStatusException(BAD_REQUEST, "Envia latitud y longitud juntas");
        // Serializa solicitudes concurrentes del mismo cliente para respetar el limite de pendientes.
        jdbc.queryForObject("SELECT id FROM clients WHERE id=? FOR UPDATE", Long.class, clientId);
        if (hires.countPending(clientId, profileId) >= 3) throw new ResponseStatusException(CONFLICT, "Maximo 3 solicitudes pendientes");
        ServiceHire hire = new ServiceHire();
        hire.setProfileId(profileId);
        hire.setClientId(clientId);
        hire.setProfessionalServiceId(request.professionalServiceId());
        hire.setDescription(request.description().trim());
        hire.setAddress(request.address());
        hire.setLatitude(request.latitude());
        hire.setLongitude(request.longitude());
        hire.setScheduledFor(request.scheduledFor());
        hire.setCreatedAt(LocalDateTime.now());
        HireDTO dto = dto(hires.saveAndFlush(hire));
        publish(dto, AppEvents.HireChanged.CREATED, profile.getClientId(), null);
        return dto;
    }

    @Transactional(readOnly = true)
    public Page<HireDTO> madeBy(Long clientId, String status, Pageable pageable) {
        HireStatus filter = status(status);
        return (filter == null ? hires.findByClientIdOrderByCreatedAtDesc(clientId, pageable)
                : hires.findByClientIdAndStatusOrderByCreatedAtDesc(clientId, filter, pageable)).map(this::dto);
    }

    @Transactional(readOnly = true)
    public Page<HireDTO> incoming(Long clientId, String status, Pageable pageable) {
        Long profileId = profileService.requireMine(clientId).getId();
        HireStatus filter = status(status);
        return (filter == null ? hires.findByProfileIdOrderByCreatedAtDesc(profileId, pageable)
                : hires.findByProfileIdAndStatusOrderByCreatedAtDesc(profileId, filter, pageable)).map(this::dto);
    }

    @Transactional(readOnly = true)
    public HireDTO get(Long clientId, Long id) {
        ServiceHire hire = hires.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada"));
        requireParty(hire, clientId);
        return dto(hire);
    }

    @Transactional
    public HireDTO decide(Long clientId, Long id, HireStatus target, HireDecisionDTO request) {
        ServiceHire hire = locked(id);
        requireProfessional(hire, clientId);
        if (hire.getStatus() != HireStatus.PENDING) throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(target);
        hire.setRespondedAt(LocalDateTime.now());
        if (request != null) {
            hire.setResponseNote(request.note());
            if (target == HireStatus.ACCEPTED) hire.setAgreedPrice(request.agreedPrice());
        }
        HireDTO dto = dto(hire);
        publish(dto, target == HireStatus.ACCEPTED ? AppEvents.HireChanged.ACCEPTED : AppEvents.HireChanged.REJECTED,
                clientId, null);
        return dto;
    }

    /** Completar cambia las estadisticas publicas: se invalida su cache. */
    @CacheEvict(value = CacheConstants.PROFESSIONAL_PLATFORM_STATS, allEntries = true)
    @Transactional
    public HireDTO complete(Long clientId, Long id) {
        ServiceHire hire = locked(id);
        requireProfessional(hire, clientId);
        if (hire.getStatus() != HireStatus.ACCEPTED) throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(HireStatus.COMPLETED);
        hire.setCompletedAt(LocalDateTime.now());
        HireDTO dto = dto(hire);
        publish(dto, AppEvents.HireChanged.COMPLETED, clientId, null);
        return dto;
    }

    @Transactional
    public HireDTO cancel(Long clientId, Long id, HireDecisionDTO request) {
        ServiceHire hire = locked(id);
        boolean professional = requireParty(hire, clientId);
        if (hire.getStatus() != HireStatus.PENDING && hire.getStatus() != HireStatus.ACCEPTED)
            throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(HireStatus.CANCELLED);
        hire.setCancelledBy(professional ? ServiceHire.BY_PROFESSIONAL : ServiceHire.BY_CLIENT);
        hire.setCancelledAt(LocalDateTime.now());
        if (request != null) hire.setResponseNote(request.note());
        HireDTO dto = dto(hire);
        publish(dto, AppEvents.HireChanged.CANCELLED, professionalClientId(hire), null);
        return dto;
    }

    /** Una resena nueva cambia las estadisticas publicas: se invalida su cache. */
    @CacheEvict(value = CacheConstants.PROFESSIONAL_PLATFORM_STATS, allEntries = true)
    @Transactional
    public HireReviewDTO review(Long clientId, Long id, HireReviewRequestDTO request) {
        ServiceHire hire = locked(id);
        if (!hire.getClientId().equals(clientId)) throw new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada");
        if (hire.getStatus() != HireStatus.COMPLETED) throw new ResponseStatusException(CONFLICT, "Solo puedes reseñar trabajos completados");
        if (reviews.existsByHireId(id)) throw new ResponseStatusException(CONFLICT, "Esta contratacion ya tiene reseña");
        ServiceHireReview review = new ServiceHireReview();
        review.setHireId(id);
        review.setProfileId(hire.getProfileId());
        review.setClientId(clientId);
        review.setRating(request.rating().shortValue());
        review.setComment(request.comment());
        review.setCreatedAt(LocalDateTime.now());
        HireReviewDTO saved;
        try { saved = reviewDto(reviews.saveAndFlush(review)); }
        catch (DataIntegrityViolationException ex) { throw new ResponseStatusException(CONFLICT, "Esta contratacion ya tiene reseña", ex); }
        publish(dto(hire), AppEvents.HireChanged.REVIEWED, professionalClientId(hire), request.rating());
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<HireReviewDTO> reviews(Long profileId, Pageable pageable) {
        profiles.findByIdAndActiveTrue(profileId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado"));
        return reviews.findByProfileIdOrderByCreatedAtDesc(profileId, pageable).map(this::reviewDto);
    }

    private HireStatus status(String value) {
        if (value == null || value.isBlank()) return null;
        try { return HireStatus.valueOf(value.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(BAD_REQUEST, "Estado invalido"); }
    }

    private ServiceHire locked(Long id) {
        return hires.findLocked(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada"));
    }

    private boolean requireParty(ServiceHire hire, Long clientId) {
        boolean professional = profiles.findById(hire.getProfileId()).map(p -> p.getClientId().equals(clientId)).orElse(false);
        if (!professional && !hire.getClientId().equals(clientId)) throw new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada");
        return professional;
    }

    private void requireProfessional(ServiceHire hire, Long clientId) {
        if (!requireParty(hire, clientId) || hire.getClientId().equals(clientId)) throw new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada");
    }

    /** Notificaciones y correos: se procesan despues del commit (AppEventNotificationListener / EventMailListener). */
    private void publish(HireDTO h, String change, Long professionalClientId, Integer rating) {
        events.publishEvent(new AppEvents.HireChanged(h.id(), change, professionalClientId, h.professionalName(),
                h.clientId(), h.clientName(), h.serviceTitle(), h.description(), h.scheduledFor(), h.agreedPrice(),
                h.responseNote(), h.cancelledBy(), rating));
    }

    private Long professionalClientId(ServiceHire hire) {
        return profiles.findById(hire.getProfileId()).map(ProfessionalProfile::getClientId).orElse(null);
    }

    private HireDTO dto(ServiceHire h) {
        Map<String, Object> names = jdbc.queryForMap("""
                SELECT p.display_name AS professional_name,p.photo AS professional_photo,c.full_name AS client_name,
                       s.title AS service_title, EXISTS(SELECT 1 FROM service_hire_reviews r WHERE r.hire_id=?) AS reviewed
                FROM professional_profiles p JOIN clients c ON c.id=? LEFT JOIN professional_services s ON s.id=? WHERE p.id=?
                """, h.getId(), h.getClientId(), h.getProfessionalServiceId(), h.getProfileId());
        return new HireDTO(h.getId(), h.getProfileId(), (String) names.get("professional_name"), (String) names.get("professional_photo"),
                h.getClientId(), (String) names.get("client_name"), h.getProfessionalServiceId(), (String) names.get("service_title"),
                h.getDescription(), h.getAddress(), h.getLatitude(), h.getLongitude(), h.getScheduledFor(), h.getAgreedPrice(),
                h.getStatus().name(), h.getCancelledBy(), h.getResponseNote(), h.getCreatedAt(), h.getRespondedAt(), h.getCompletedAt(),
                h.getCancelledAt(), Boolean.TRUE.equals(names.get("reviewed")));
    }

    private HireReviewDTO reviewDto(ServiceHireReview r) {
        Map<String, Object> names = jdbc.queryForMap("""
                SELECT c.full_name AS client_name,c.photo AS client_photo,s.title AS service_title
                FROM clients c JOIN service_hires h ON h.id=? LEFT JOIN professional_services s ON s.id=h.professional_service_id WHERE c.id=?
                """, r.getHireId(), r.getClientId());
        return new HireReviewDTO(r.getId(), r.getHireId(), r.getProfileId(), r.getClientId(), (String) names.get("client_name"),
                (String) names.get("client_photo"), (String) names.get("service_title"), r.getRating(), r.getComment(), r.getCreatedAt());
    }
}
