package com.apiproject.services.client;

import com.apiproject.DTOs.Auth.ChangePasswordRequestDTO;
import com.apiproject.DTOs.Auth.LoginClientResponseDTO;
import com.apiproject.DTOs.Auth.RegisterClientRequestDTO;
import com.apiproject.DTOs.Client.ClientResponseDTO;
import com.apiproject.DTOs.Client.PaymentCardRequestDTO;
import com.apiproject.DTOs.Client.PaymentCardResponseDTO;
import com.apiproject.DTOs.Client.UpdateClientRequestDTO;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.client.PaymentCard;
import com.apiproject.entities.client.UserClient;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.client.PaymentCardRepository;
import com.apiproject.repositories.projection.ClientHistoryProjection;
import com.apiproject.security.JwtService;
import com.apiproject.services.auth.EmailVerificationService;
import com.apiproject.services.auth.RefreshTokenService;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
// Reunimos los datos, tarjetas y acceso del cliente; cada cambio se valida contra la cuenta que lo pide.
public class ClientService {
    private final ClientRepository clientRepository;
    private final PaymentCardRepository paymentCardRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final EmailVerificationService emailVerificationService;
    private final Cloudinary cloudinary;

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.CLIENT_HISTORY, key = "#userId", sync = true)
    // Traemos el historial de compras del cliente desde la vista que une ventas normales y segunda mano.
    public List<ClientHistoryProjection> showBuys(Long userId) {
        return clientRepository.showClientBuy(userId);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.CLIENT_HISTORY,
            key = "#userId + '-' + #page + '-' + #size + '-' + #sort", sync = true)
    // Paginamos el historial para que una cuenta con muchas compras no cargue todo de golpe.
    public Page<ClientHistoryProjection> showBuysPaginated(Long userId, int page, int size, String sort) {
        validateHistoryPagination(page, size);
        return clientRepository.showClientBuyPaginated(userId, PageRequest.of(page, size, resolveHistorySort(sort)));
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.CLIENT_RESPONSE, key = "#id", sync = true)
    // Buscamos los datos publicos del cliente por su id.
    public ClientResponseDTO searForClientId(Long id) {
        return clientRepository.findSummaryById(id)
                .map(this::toClientResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.CLIENT_PROFILE_PHOTO, key = "#clientId", sync = true)
    // Devolvemos la foto del perfil si existe.
    public ResponseEntity<Void> obtenerFotoPerfil(Long clientId) {
        validateAuthenticatedClient(clientId);

        UserClient userClient = clientRepository.findById(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        if (isRemoteUrl(userClient.getPhoto())) {
            return ResponseEntity.status(FOUND)
                    .location(URI.create(userClient.getPhoto()))
                    .build();
        }

        if (!StringUtils.hasText(userClient.getPhoto())) {
            throw new ResponseStatusException(NOT_FOUND, "El cliente no tiene foto de perfil");
        }

        return ResponseEntity.status(FOUND)
                .location(URI.create(cloudinary.url().secure(true).generate(userClient.getPhoto())))
                .build();
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheConstants.CLIENT_RESPONSE, key = "#clientId"),
            evict = @CacheEvict(value = CacheConstants.CLIENT_PROFILE_PHOTO, key = "#clientId")
    )
    // Subimos la foto y guardamos su referencia en el perfil del cliente.
    public ClientResponseDTO subirFotoPerfil(Long clientId, MultipartFile file) throws IOException {
        validateAuthenticatedClient(clientId);
        validateProfilePhoto(file);

        UserClient userClient = clientRepository.findById(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        Map<String, Object> uploadResult = cloudinary.uploader().upload(
                file.getBytes(),
                ObjectUtils.asMap("folder", "clientes/perfiles")
        );

        String oldPhoto = userClient.getPhoto();
        userClient.setPhoto((String) uploadResult.get("secure_url"));
        clientRepository.save(userClient);
        deletePreviousPhotoIfPossible(oldPhoto);

        return toClientResponse(userClient);
    }

    @Transactional
    @CachePut(value = CacheConstants.CLIENT_RESPONSE, key = "#id")
    // Actualizamos los datos permitidos y pedimos verificar otra vez si cambia el correo.
    public ClientResponseDTO modifyData(Long id, UpdateClientRequestDTO request) {
        validateAuthenticatedClient(id);
        if (request == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }

        UserClient existing = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        Optional.ofNullable(request.fullName())
                .map(name -> requireText(name, "fullName", 255))
                .ifPresent(existing::setFullName);
        Optional.ofNullable(request.email())
                .ifPresent(email -> {
                    validateEmailForUpdate(email);
                    String trimmed = email.trim();
                    validateUniqueEmailForUpdate(trimmed, id);
                    boolean changed = !trimmed.equalsIgnoreCase(existing.getEmail());
                    existing.setEmail(trimmed);
                    if (changed) {
                        // correo nuevo = hay que verificarlo; la sesion actual sigue (puede corregir un error)
                        existing.setEmailVerified(false);
                        emailVerificationService.sendVerification(id, "CLIENT", trimmed, existing.getFullName());
                    }
                });
        Optional.ofNullable(request.phone()).ifPresent(existing::setPhone);
        Optional.ofNullable(request.address()).ifPresent(existing::setAddress);
        Optional.ofNullable(request.colorTypes()).ifPresent(existing::setColorTypes);

        clientRepository.save(existing);

        return toClientResponse(existing);
    }

    /**
     * Cambia la contrasena del cliente autenticado exigiendo la vigente.
     * 400 (no 401, para que el front no cierre la sesion) si la actual no coincide,
     * si la nueva tiene menos de 8 caracteres, es igual a la actual o la cuenta no tiene
     * contrasena local (alta con Google).
     */
    @Transactional
    public void changePassword(Long id, ChangePasswordRequestDTO request) {
        validateAuthenticatedClient(id);
        if (request == null || !StringUtils.hasText(request.currentPassword())
                || !StringUtils.hasText(request.newPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "currentPassword y newPassword son obligatorios");
        }
        if (request.newPassword().length() < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "La nueva contrasena debe tener al menos " + MIN_PASSWORD_LENGTH + " caracteres");
        }

        UserClient client = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        if (!StringUtils.hasText(client.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Tu cuenta inicia sesion con Google y no tiene contrasena local");
        }
        if (!passwordEncoder.matches(request.currentPassword(), client.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "La contrasena actual no es correcta");
        }
        if (passwordEncoder.matches(request.newPassword(), client.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "La nueva contrasena debe ser distinta de la actual");
        }

        clientRepository.updatePasswordById(id, passwordEncoder.encode(request.newPassword()));
        // Cambiar la contrasena cierra las demas sesiones (quien la tuviera pierde su refresh)
        refreshTokenService.revokeAll(id, "CLIENT");
    }

    private static final int MIN_PASSWORD_LENGTH = 8;

    /** Recorta y exige texto no vacio con largo maximo (para campos opcionales que SI vienen). */
    private static String requireText(String value, String field, int maxLength) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, field + " no puede estar vacio");
        }
        if (trimmed.length() > maxLength) {
            throw new ResponseStatusException(BAD_REQUEST, field + " no puede superar " + maxLength + " caracteres");
        }
        return trimmed;
    }

    @Transactional
    // Validamos credenciales y verificacion de correo antes de abrir la sesion.
    public LoginClientResponseDTO loginClient(String email, String password) {
        validateCredentials(email, password);

        UserClient userClient = clientRepository.findLoginByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Usuario o contrasena incorrectos"));

        if (!passwordMatches(password, userClient)) {
            throw new ResponseStatusException(UNAUTHORIZED, "Usuario o contrasena incorrectos");
        }
        // despues de validar la contrasena: un 403 no revela que el correo existe
        EmailVerificationService.requireVerified(userClient.isEmailVerified());

        String token = jwtService.generateClientToken(userClient.getId(), userClient.getEmail(), "CLIENT");
        return LoginClientResponseDTO.fromClient(userClient, token,
                refreshTokenService.issue(userClient.getId(), "CLIENT"));
    }

    /**
     * Crea la cuenta SIN verificar y manda el enlace al correo. No inicia sesion: token y
     * refreshToken van en null hasta que verifique y haga login.
     */
    @Transactional
    public LoginClientResponseDTO register(RegisterClientRequestDTO registerClientRequestDTO) {
        validateRegisterRequest(registerClientRequestDTO);
        validateUniqueEmail(registerClientRequestDTO.email());

        UserClient userClient = new UserClient();
        userClient.setPassword(passwordEncoder.encode(registerClientRequestDTO.password()));
        userClient.setFullName(registerClientRequestDTO.fullName());
        userClient.setEmail(registerClientRequestDTO.email());
        userClient.setPhone(registerClientRequestDTO.phone());
        userClient.setAddress(registerClientRequestDTO.address());

        UserClient savedClient = clientRepository.save(userClient);
        emailVerificationService.sendVerification(savedClient.getId(), "CLIENT", savedClient.getEmail(), savedClient.getFullName());
        return LoginClientResponseDTO.pendingVerification(savedClient);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConstants.PAYMENT_CARDS, key = "#authenticatedClientId"),
            @CacheEvict(value = CacheConstants.CLIENT_RESPONSE, key = "#authenticatedClientId")
    })
    // Agregamos una tarjeta simulada a la cuenta autenticada.
    public PaymentCardResponseDTO addPaymentCard(PaymentCardRequestDTO requestDTO, Long authenticatedClientId) {
        validateAuthenticatedClient(authenticatedClientId);

        if (requestDTO == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        if (requestDTO.lastFour() == null || !requestDTO.lastFour().matches("\\d{4}")) {
            throw new ResponseStatusException(BAD_REQUEST, "lastFour debe tener exactamente 4 digitos");
        }

        if (!clientRepository.existsById(authenticatedClientId)) {
            throw new ResponseStatusException(BAD_REQUEST, "Cliente no encontrado: " + authenticatedClientId);
        }
        UserClient userClient = clientRepository.getReferenceById(authenticatedClientId);

        PaymentCard paymentCard = new PaymentCard();
        paymentCard.setUserClient(userClient);
        paymentCard.setCardHolderName(requestDTO.cardHolderName());
        paymentCard.setBrand(requestDTO.brand());
        paymentCard.setLastFour(requestDTO.lastFour());
        paymentCard.setActive(requestDTO.active() == null || requestDTO.active());

        return PaymentCardResponseDTO.fromEntity(paymentCardRepository.save(paymentCard));
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.PAYMENT_CARDS, key = "#authenticatedClientId", sync = true)
    // Listamos solo las tarjetas de la cuenta autenticada.
    public List<PaymentCardResponseDTO> getPaymentCards(Long authenticatedClientId) {
        validateAuthenticatedClient(authenticatedClientId);

        return paymentCardRepository.findDetailsByUserClientIdOrderByCreatedAtDesc(authenticatedClientId).stream()
                .map(PaymentCardResponseDTO::fromProjection)
                .toList();
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConstants.PAYMENT_CARDS, key = "#authenticatedClientId"),
            @CacheEvict(value = CacheConstants.CLIENT_RESPONSE, key = "#authenticatedClientId")
    })
    // Activamos o desactivamos una tarjeta solo si pertenece al cliente.
    public PaymentCardResponseDTO updatePaymentCardStatus(Long cardId, boolean active, Long authenticatedClientId) {
        validateAuthenticatedClient(authenticatedClientId);

        int updatedRows = paymentCardRepository.updateActiveByIdAndUserClientId(cardId, authenticatedClientId, active);
        if (updatedRows == 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Tarjeta no encontrada o sin permiso: " + cardId);
        }

        return paymentCardRepository.findDetailsById(cardId)
                .map(PaymentCardResponseDTO::fromProjection)
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Tarjeta no encontrada: " + cardId));
    }

    private boolean passwordMatches(String rawPassword, UserClient userClient) {
        String storedPassword = userClient.getPassword();
        if (storedPassword == null || storedPassword.isBlank()) {
            return false;
        }

        // Solo BCrypt (legacy en texto plano cifradas en V9).
        return passwordEncoder.matches(rawPassword, storedPassword);
    }

    private ClientResponseDTO toClientResponse(UserClient userClient) {
        return new ClientResponseDTO(
                userClient.getId(),
                userClient.getFullName(),
                userClient.getEmail(),
                userClient.getPhone(),
                userClient.getPaymentCards(),
                userClient.getAddress(),
                userClient.getCreatedAt(),
                userClient.getPhoto(),
                userClient.getColorTypes());
    }

    // la parte de fotos fue implementada con ayuda de la IA (linea 262 - 313)
    private void deletePreviousPhotoIfPossible(String oldPhoto) {
        if (!StringUtils.hasText(oldPhoto)) {
            return;
        }

        try {
            String publicId = resolveCloudinaryPublicId(oldPhoto);
            if (StringUtils.hasText(publicId)) {
                cloudinary.uploader().destroy(publicId, ObjectUtils.emptyMap());
            }
        } catch (IOException ignored) {
            // Old photo cleanup should not block a successful new upload.
        }
    }

    private void validateProfilePhoto(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "No se puede cargar un archivo vacio");
        }

        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new ResponseStatusException(BAD_REQUEST, "Solo se permiten archivos de imagen");
        }
    }

    private boolean isRemoteUrl(String photo) {
        return StringUtils.hasText(photo) && (photo.startsWith("http://") || photo.startsWith("https://"));
    }

    private String resolveCloudinaryPublicId(String photo) {
        if (!isRemoteUrl(photo)) {
            return photo;
        }

        URI photoUri = URI.create(photo);
        String path = photoUri.getPath();
        String uploadMarker = "/upload/";
        int uploadIndex = path.indexOf(uploadMarker);
        if (uploadIndex < 0) {
            return null;
        }

        String publicPath = path.substring(uploadIndex + uploadMarker.length());
        String[] pathParts = publicPath.split("/", 2);
        if (pathParts.length == 2 && pathParts[0].matches("v\\d+")) {
            publicPath = pathParts[1];
        }

        return StringUtils.stripFilenameExtension(publicPath);
    }

    private void validateHistoryPagination(int page, int size) {
        if (size < 1 || size > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "size debe estar entre 1 y 100");
        }
        if (page < 0) {
            throw new ResponseStatusException(BAD_REQUEST, "page no puede ser negativo");
        }
    }

    /**
     * Convierte "occurredAt,desc" (convención Spring Data) al Sort sobre la vista de historial.
     * Cualquier campo distinto de occurredAt cae al orden por defecto (fecha DESC), igual que antes.
     */
    /** Desempate estable entre paginas: el historial une ventas normales y de segunda mano (V16). */
    private static final Sort HISTORY_TIEBREAK = Sort.by(Sort.Direction.ASC, "sale_type")
            .and(Sort.by(Sort.Direction.DESC, "sale_item_id"));

    private Sort resolveHistorySort(String sort) {
        String[] parts = sort.split(",");
        String field = parts[0].trim();
        boolean desc = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc");

        if (field.equalsIgnoreCase("occurredAt") || field.equalsIgnoreCase("occurred_at")) {
            Sort byDate = desc ? Sort.by(Sort.Direction.DESC, "occurred_at")
                               : Sort.by(Sort.Direction.ASC, "occurred_at");
            return byDate.and(HISTORY_TIEBREAK);
        }
        return Sort.by(Sort.Direction.DESC, "occurred_at").and(HISTORY_TIEBREAK);
    }

    private void validateAuthenticatedClient(Long authenticatedClientId) {
        if (authenticatedClientId == null) {
            throw new ResponseStatusException(FORBIDDEN, "No puedes acceder a datos de otro cliente");
        }
    }

    private void validateCredentials(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Email y password son obligatorios");
        }
    }

    private void validateRegisterRequest(RegisterClientRequestDTO registerClientRequestDTO) {
        if (registerClientRequestDTO == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        if (registerClientRequestDTO.password() == null || registerClientRequestDTO.password().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El password es obligatorio");
        }
        if (registerClientRequestDTO.fullName() == null || registerClientRequestDTO.fullName().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El fullName es obligatorio");
        }
        if (registerClientRequestDTO.email() == null || registerClientRequestDTO.email().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El email es obligatorio");
        }
    }

    private void validateEmailForUpdate(String email) {
        if (!StringUtils.hasText(email)) {
            throw new ResponseStatusException(BAD_REQUEST, "El email no puede estar vacio");
        }
    }

    private void validateUniqueEmail(String email) {
        if (clientRepository.existsByEmail(email)) {
            throw new ResponseStatusException(CONFLICT, "El email ya esta registrado");
        }
    }

    private void validateUniqueEmailForUpdate(String email, Long id) {
        clientRepository.findLoginByEmail(email)
                .filter(client -> !client.getId().equals(id))
                .ifPresent(client -> {
                    throw new ResponseStatusException(CONFLICT, "El email ya esta registrado");
                });
    }
}
