package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.*;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.admin.ServiceOffered;
import com.apiproject.entities.professional.*;
import com.apiproject.enums.HireStatus;
import com.apiproject.events.AppEvents;
import com.apiproject.repositories.admin.ServiceOfferedRepository;
import com.apiproject.repositories.professional.*;
import com.apiproject.services.admin.ServiceCuponService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
// Llevamos una contratacion desde la solicitud hasta el cierre y avisamos a las dos partes cuando cambia.
public class ServiceHireService {
    private final ServiceHireRepository hires;
    private final ServiceHireReviewRepository reviews;
    private final ProfessionalProfileRepository profiles;
    private final ServiceOfferedRepository services;
    private final ServiceCuponService serviceCupons;
    private final ProfessionalProfileService profileService;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    @Transactional
    // Validamos el servicio y el cupon, limitamos solicitudes pendientes y guardamos la contratacion.
    public HireDTO create(Long clientId, Long profileId, HireRequestDTO request) {
        ProfessionalProfile profile = profiles.findByIdAndActiveTrue(profileId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Profesional no encontrado"));
        if (!profile.isAvailable()) throw new ResponseStatusException(CONFLICT, "El profesional no esta recibiendo trabajos");
        // V29: el profesional es un ADMIN y quien contrata un CLIENT; no hay autocontratacion posible.
        if (request.professionalServiceId() != null) {
            ServiceOffered offering = services.findByIdAndUserAdminId(request.professionalServiceId(), profile.getAdminId())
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
        ServiceCuponService.HireCouponResolution cupon = request.cuponCode() == null || request.cuponCode().isBlank()
                ? null : serviceCupons.resolveForHire(request.cuponCode(), clientId, profile.getAdminId(), request.professionalServiceId());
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
        if (cupon != null) {
            hire.setServiceCuponId(cupon.cuponId());
            hire.setDiscountPercent(cupon.discountPercent());
        }
        hire = hires.saveAndFlush(hire);
        if (cupon != null) serviceCupons.redeemForHire(cupon, hire.getId());
        HireDTO dto = dto(hire);
        publish(dto, AppEvents.HireChanged.CREATED, profile.getAdminId(), null);
        return dto;
    }

    @Transactional(readOnly = true)
    // Paginamos las solicitudes hechas por el cliente.
    public Page<HireDTO> madeBy(Long clientId, String status, Pageable pageable) {
        HireStatus filter = status(status);
        return (filter == null ? hires.findByClientIdOrderByCreatedAtDesc(clientId, pageable)
                : hires.findByClientIdAndStatusOrderByCreatedAtDesc(clientId, filter, pageable)).map(this::dto);
    }

    /** Solicitudes recibidas por el ADMIN profesional. */
    @Transactional(readOnly = true)
    public Page<HireDTO> incoming(Long adminId, String status, Pageable pageable) {
        Long profileId = profileService.requireMine(adminId).getId();
        HireStatus filter = status(status);
        return (filter == null ? hires.findByProfileIdOrderByCreatedAtDesc(profileId, pageable)
                : hires.findByProfileIdAndStatusOrderByCreatedAtDesc(profileId, filter, pageable)).map(this::dto);
    }

    /** Detalle para sus dos partes: el CLIENT que contrato o el ADMIN contratado. */
    @Transactional(readOnly = true)
    public HireDTO get(Party party, Long id) {
        ServiceHire hire = hires.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada"));
        requireParty(hire, party);
        return dto(hire);
    }

    @Transactional
    // Aceptamos o rechazamos una solicitud pendiente con bloqueo para evitar decisiones dobles.
    public HireDTO decide(Long adminId, Long id, HireStatus target, HireDecisionDTO request) {
        ServiceHire hire = locked(id);
        requireProfessional(hire, adminId);
        if (hire.getStatus() != HireStatus.PENDING) throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(target);
        if (target == HireStatus.REJECTED && hire.getServiceCuponId() != null)
            serviceCupons.restoreForHire(hire.getServiceCuponId(), hire.getId());
        hire.setRespondedAt(LocalDateTime.now());
        if (request != null) {
            hire.setResponseNote(request.note());
            if (target == HireStatus.ACCEPTED) hire.setAgreedPrice(request.agreedPrice());
        }
        HireDTO dto = dto(hire);
        publish(dto, target == HireStatus.ACCEPTED ? AppEvents.HireChanged.ACCEPTED : AppEvents.HireChanged.REJECTED,
                adminId, null);
        return dto;
    }

    /** Completar cambia las estadisticas publicas: se invalida su cache. */
    @CacheEvict(value = CacheConstants.PROFESSIONAL_PLATFORM_STATS, allEntries = true)
    @Transactional
    public HireDTO complete(Long adminId, Long id) {
        ServiceHire hire = locked(id);
        requireProfessional(hire, adminId);
        if (hire.getStatus() != HireStatus.ACCEPTED) throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(HireStatus.COMPLETED);
        hire.setCompletedAt(LocalDateTime.now());
        HireDTO dto = dto(hire);
        publish(dto, AppEvents.HireChanged.COMPLETED, adminId, null);
        return dto;
    }

    @Transactional
    // Cancelamos una solicitud abierta y devolvemos el uso del cupon si lo tenia.
    public HireDTO cancel(Party party, Long id, HireDecisionDTO request) {
        ServiceHire hire = locked(id);
        boolean professional = requireParty(hire, party);
        if (hire.getStatus() != HireStatus.PENDING && hire.getStatus() != HireStatus.ACCEPTED)
            throw new ResponseStatusException(CONFLICT, "Estado de contratacion invalido");
        hire.setStatus(HireStatus.CANCELLED);
        if (hire.getServiceCuponId() != null)
            serviceCupons.restoreForHire(hire.getServiceCuponId(), hire.getId());
        hire.setCancelledBy(professional ? ServiceHire.BY_PROFESSIONAL : ServiceHire.BY_CLIENT);
        hire.setCancelledAt(LocalDateTime.now());
        if (request != null) hire.setResponseNote(request.note());
        HireDTO dto = dto(hire);
        publish(dto, AppEvents.HireChanged.CANCELLED, professionalAdminId(hire), null);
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
        publish(dto(hire), AppEvents.HireChanged.REVIEWED, professionalAdminId(hire), request.rating());
        return saved;
    }

    @Transactional(readOnly = true)
    // Listamos las resenas verificadas del perfil con paginacion.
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

    /**
     * Quien llama: los ids de clients y de users son espacios distintos (pueden coincidir en numero),
     * asi que la parte se decide por el tipo de cuenta del JWT, nunca solo por el id.
     */
    public record Party(Long id, boolean admin) {
        public static Party client(Long id) { return new Party(id, false); }
        public static Party admin(Long id) { return new Party(id, true); }
    }

    /** true si es el profesional (ADMIN), false si es quien contrato; 404 si no es parte. */
    private boolean requireParty(ServiceHire hire, Party party) {
        boolean belongs = party.admin()
                ? profiles.findById(hire.getProfileId()).map(p -> p.getAdminId().equals(party.id())).orElse(false)
                : hire.getClientId().equals(party.id());
        if (!belongs) throw new ResponseStatusException(NOT_FOUND, "Contratacion no encontrada");
        return party.admin();
    }

    private void requireProfessional(ServiceHire hire, Long adminId) {
        requireParty(hire, Party.admin(adminId));
    }

    /** Notificaciones y correos: se procesan despues del commit (AppEventNotificationListener / EventMailListener). */
    private void publish(HireDTO h, String change, Long professionalAdminId, Integer rating) {
        events.publishEvent(new AppEvents.HireChanged(h.id(), change, professionalAdminId, h.professionalName(),
                h.clientId(), h.clientName(), h.serviceTitle(), h.description(), h.scheduledFor(), h.agreedPrice(),
                h.responseNote(), h.cancelledBy(), rating));
    }

    private Long professionalAdminId(ServiceHire hire) {
        return profiles.findById(hire.getProfileId()).map(ProfessionalProfile::getAdminId).orElse(null);
    }

    private HireDTO dto(ServiceHire h) {
        // Juntamos nombres, servicio y cupon en una consulta para armar la respuesta de la contratacion.
        Map<String, Object> names = jdbc.queryForMap("""
                SELECT COALESCE(p.display_name, u.business_name, u.full_name) AS professional_name,
                       u.profile_photo_url AS professional_photo, c.full_name AS client_name,
                       s.name_of_service AS service_title, EXISTS(SELECT 1 FROM service_hire_reviews r WHERE r.hire_id=?) AS reviewed,
                       sc.service_cupon_code AS cupon_code
                FROM professional_profiles p JOIN users u ON u.id=p.admin_id JOIN clients c ON c.id=?
                LEFT JOIN services_offered s ON s.id=? LEFT JOIN services_cupon sc ON sc.id=? WHERE p.id=?
                """, h.getId(), h.getClientId(), h.getProfessionalServiceId(), h.getServiceCuponId(), h.getProfileId());
        return new HireDTO(h.getId(), h.getProfileId(), (String) names.get("professional_name"), (String) names.get("professional_photo"),
                h.getClientId(), (String) names.get("client_name"), h.getProfessionalServiceId(), (String) names.get("service_title"),
                h.getDescription(), h.getAddress(), h.getLatitude(), h.getLongitude(), h.getScheduledFor(), h.getAgreedPrice(),
                h.getStatus().name(), h.getCancelledBy(), h.getResponseNote(), h.getCreatedAt(), h.getRespondedAt(), h.getCompletedAt(),
                h.getCancelledAt(), Boolean.TRUE.equals(names.get("reviewed")),
                (String) names.get("cupon_code"), h.getDiscountPercent(), finalPrice(h.getAgreedPrice(), h.getDiscountPercent()));
    }

    /** agreedPrice - discount% (HALF_UP a 2 decimales); sin precio = null; sin cupon = agreedPrice. */
    static BigDecimal finalPrice(BigDecimal agreedPrice, BigDecimal discountPercent) {
        if (agreedPrice == null) return null;
        if (discountPercent == null) return agreedPrice.setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = agreedPrice.multiply(discountPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return agreedPrice.subtract(discount).setScale(2, RoundingMode.HALF_UP);
    }

    private HireReviewDTO reviewDto(ServiceHireReview r) {
        Map<String, Object> names = jdbc.queryForMap("""
                SELECT c.full_name AS client_name,c.photo AS client_photo,s.name_of_service AS service_title
                FROM clients c JOIN service_hires h ON h.id=? LEFT JOIN services_offered s ON s.id=h.professional_service_id WHERE c.id=?
                """, r.getHireId(), r.getClientId());
        return new HireReviewDTO(r.getId(), r.getHireId(), r.getProfileId(), r.getClientId(), (String) names.get("client_name"),
                (String) names.get("client_photo"), (String) names.get("service_title"), r.getRating(), r.getComment(), r.getCreatedAt());
    }
}
