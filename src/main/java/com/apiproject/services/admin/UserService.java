package com.apiproject.services.admin;

import com.apiproject.DTOs.Admin.BusinessModulesRequestDTO;
import com.apiproject.DTOs.Admin.UpdateAdminRequestDTO;
import com.apiproject.DTOs.Admin.UpdateStoreLocationRequestDTO;
import com.apiproject.DTOs.Admin.UserResponseDTO;
import com.apiproject.DTOs.Auth.ChangePasswordRequestDTO;
import com.apiproject.DTOs.Auth.LoginAdminResponseDTO;
import com.apiproject.DTOs.Auth.RegisterAdminRequestDTO;
import com.apiproject.DTOs.Client.ClientDescriptionAboutUsersDTO;
import com.apiproject.config.CacheConstants;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.events.AppEvents;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.security.JwtService;
import com.apiproject.services.auth.EmailVerificationService;
import com.apiproject.services.auth.RefreshTokenService;
import com.apiproject.services.general.StoreLocatorService;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import lombok.AllArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.*;

/**
 * Cuenta del admin (el dueño del negocio): registro, login, perfil, foto, ubicacion de la tienda y
 * modulos activos. El perfil va cacheado y cada cambio lo reescribe en la cache (@CachePut) y limpia
 * la ficha publica de la tienda.
 */
@Service
@AllArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final EmailVerificationService emailVerificationService;
    private final Cloudinary cloudinary;
    private final CacheManager cacheManager;
    private final ApplicationEventPublisher events;

    // Cambia la foto de perfil: borra la anterior de Cloudinary y sube la nueva a la carpeta "perfiles"
    @CachePut(value = CacheConstants.USER_RESPONSE, key = "#userId")
    @CacheEvict(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#userId")
    public UserResponseDTO subirFotoPerfil(Long userId, MultipartFile file) throws IOException {
        UserAdmin userAdmin = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        if (file.isEmpty()) {
            throw new IOException("No se puede cargar el archivo.");
        }

        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IOException("Solo se permiten archivos de imagen.");
        }

        if (userAdmin.getProfilePhoto() != null) {
            cloudinary.uploader().destroy(userAdmin.getProfilePhoto(), ObjectUtils.emptyMap());
        }

        Map<String, Object> uploadResult = cloudinary.uploader().upload(
                file.getBytes(),
                ObjectUtils.asMap("folder", "perfiles")
        );

        userAdmin.setProfilePhoto((String) uploadResult.get("public_id"));
        userAdmin.setProfilePhotoUrl((String) uploadResult.get("secure_url"));
        userRepository.save(userAdmin);

        return toUserResponse(userAdmin);
    }

    /**
     * Edita el perfil del admin autenticado. Solo campos del DTO (null = no se toca);
     * texto no puede venir vacio, email con formato valido y no usado por otro admin (409,
     * sin distinguir mayusculas). Telefono negativo -> 400 (0 se acepta: el front manda 0 sin telefono).
     * Refresca el cache del perfil y evicta la ficha publica de la tienda (businessName).
     */
    @Transactional
    @CachePut(value = CacheConstants.USER_RESPONSE, key = "#id")
    @CacheEvict(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#id")
    public UserResponseDTO modifyData(Long id, UpdateAdminRequestDTO request){
        if (request == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        UserAdmin existing = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        Optional.ofNullable(request.fullName())
                .map(name -> requireText(name, "fullName", 255))
                .ifPresent(existing::setFullName);
        Optional.ofNullable(request.businessName())
                // Hay cuentas con businessName vacio (no lo llenaron): si el formulario lo reenvia
                // vacio tal cual, no se toca en vez de dar 400. Borrar uno que ya existe sigue siendo 400.
                .filter(name -> !(name.isBlank() && !StringUtils.hasText(existing.getBusinessName())))
                .map(name -> requireText(name, "businessName", 255))
                .ifPresent(existing::setBusinessName);
        Optional.ofNullable(request.email())
                // Se guarda tal cual (recortado): el login busca el email exacto.
                .map(email -> requireText(email, "email", 255))
                .ifPresent(email -> {
                    if (!EMAIL_PATTERN.matcher(email).matches()) {
                        throw new ResponseStatusException(BAD_REQUEST, "El email no tiene un formato valido");
                    }
                    boolean changed = !email.equalsIgnoreCase(existing.getEmail());
                    if (changed && userRepository.existsByEmailAndIdNot(email, id)) {
                        throw new ResponseStatusException(CONFLICT, "El email ya esta registrado");
                    }
                    existing.setEmail(email);
                    if (changed) {
                        // correo nuevo = hay que verificarlo; la sesion actual sigue (puede corregir un error)
                        existing.setEmailVerified(false);
                        emailVerificationService.sendVerification(id, "ADMIN", email, existing.getFullName());
                    }
                });
        Optional.ofNullable(request.phone()).ifPresent(phone -> {
            if (phone < 0) {
                throw new ResponseStatusException(BAD_REQUEST, "El telefono no es valido");
            }
            existing.setPhone(phone);
        });
        Optional.ofNullable(request.colorTypes()).ifPresent(existing::setColorTypes);

        userRepository.save(existing);

        return toUserResponse(existing);
    }

    /**
     * Cambia la contrasena del admin autenticado: pide la actual (400 si no coincide), la nueva
     * con minimo 8 caracteres y distinta de la actual. Errores en 400 (no 401) para que el front
     * no cierre la sesion. Al cambiarla se revocan todos sus refresh tokens.
     */
    @Transactional
    public void changePassword(Long id, ChangePasswordRequestDTO request) {
        if (request == null || !StringUtils.hasText(request.currentPassword())
                || !StringUtils.hasText(request.newPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "currentPassword y newPassword son obligatorios");
        }
        if (request.newPassword().length() < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "La nueva contrasena debe tener al menos " + MIN_PASSWORD_LENGTH + " caracteres");
        }
        UserAdmin admin = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        if (!StringUtils.hasText(admin.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Tu cuenta inicia sesion con Google y no tiene contrasena local");
        }
        if (!passwordEncoder.matches(request.currentPassword(), admin.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "La contrasena actual no es correcta");
        }
        if (passwordEncoder.matches(request.newPassword(), admin.getPassword())) {
            throw new ResponseStatusException(BAD_REQUEST, "La nueva contrasena debe ser distinta de la actual");
        }
        userRepository.updatePasswordById(id, passwordEncoder.encode(request.newPassword()));
        refreshTokenService.revokeAll(id, "ADMIN");
    }

    private static final int MIN_PASSWORD_LENGTH = 8;

    /**
     * Fija la ubicacion de la tienda del admin autenticado (V17): lat/lng obligatorias y en
     * rango (400 si no), redondeadas a 6 decimales; address opcional (vacio = null, max 255).
     * Refresca el perfil y evicta la ficha publica de la tienda.
     */
    @Transactional
    @CachePut(value = CacheConstants.USER_RESPONSE, key = "#id")
    @CacheEvict(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#id")
    public UserResponseDTO updateLocation(Long id, UpdateStoreLocationRequestDTO request) {
        if (request == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        StoreLocatorService.validateCoordinates(request.latitude(), request.longitude());
        String address = request.address() == null || request.address().isBlank()
                ? null : request.address().trim();
        if (address != null && address.length() > 255) {
            throw new ResponseStatusException(BAD_REQUEST, "address no puede superar 255 caracteres");
        }
        UserAdmin existing = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        existing.setLatitude(BigDecimal.valueOf(request.latitude()).setScale(6, RoundingMode.HALF_UP));
        existing.setLongitude(BigDecimal.valueOf(request.longitude()).setScale(6, RoundingMode.HALF_UP));
        existing.setStoreAddress(address);
        userRepository.save(existing);
        return toUserResponse(existing);
    }

    /**
     * Modulos del negocio (V29): TIENDA y/o SERVICIOS, al menos uno (400 si los dos son false o falta alguno).
     * Sin tienda, sus productos dejan de salir en el catalogo, el mapa y el buscador. Sin servicios, su perfil
     * profesional queda inactivo (no se borra) y deja de salir en /api/professionals/nearby; al volver a
     * activarlos el perfil reaparece.
     */
    @Transactional
    @CachePut(value = CacheConstants.USER_RESPONSE, key = "#id")
    @CacheEvict(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#id")
    public UserResponseDTO updateBusinessModules(Long id, BusinessModulesRequestDTO request) {
        if (request == null || request.storeEnabled() == null || request.servicesEnabled() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "storeEnabled y servicesEnabled son obligatorios");
        }
        if (!request.storeEnabled() && !request.servicesEnabled()) {
            throw new ResponseStatusException(BAD_REQUEST, "Activa al menos un modulo: tienda o servicios");
        }
        UserAdmin existing = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        existing.setStoreEnabled(request.storeEnabled());
        existing.setServicesEnabled(request.servicesEnabled());
        userRepository.save(existing);
        events.publishEvent(new AppEvents.BusinessModulesChanged(id, request.servicesEnabled()));
        return toUserResponse(existing);
    }

    /** Quita la ubicacion: la tienda deja de salir en /api/stores/nearby. Idempotente. */
    @Transactional
    @CachePut(value = CacheConstants.USER_RESPONSE, key = "#id")
    @CacheEvict(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#id")
    public UserResponseDTO clearLocation(Long id) {
        UserAdmin existing = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        existing.setLatitude(null);
        existing.setLongitude(null);
        existing.setStoreAddress(null);
        userRepository.save(existing);
        return toUserResponse(existing);
    }

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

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

    // Perfil del admin (cacheado; sync para que varias peticiones a la vez no vayan todas a la BD)
    @Cacheable(value = CacheConstants.USER_RESPONSE, key = "#id", sync = true)
    public UserResponseDTO getUserAdmin (Long id){
        return userRepository.findProfileById(id)
                .map(this::toUserResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    @Cacheable(value = CacheConstants.CLIENT_DESCRIPTIONS, key = "#id")
    // obtenemos el usuario para la tienda
    public ClientDescriptionAboutUsersDTO getUserAdminForStore (Long id){

        // Usamos un DTO para no traer datos sensibles al front end
        return userRepository.findProfileById(id)
                .map(this::toStoreResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    // Login con correo y contraseña: si todo sale bien devuelve el JWT y el refresh token
    public LoginAdminResponseDTO login(String email, String password) {
        validateCredentials(email, password);

        UserAdmin userAdmin = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Correo o contrasena incorrectos"));

        if (!passwordMatches(password, userAdmin)) {
            throw new ResponseStatusException(UNAUTHORIZED, "Correo o contrasena incorrectos");
        }
        // despues de validar la contrasena: un 403 no revela que el correo existe
        EmailVerificationService.requireVerified(userAdmin.isEmailVerified());

        String token = jwtService.generateAdminToken(userAdmin.getId(), userAdmin.getEmail(), "ADMIN");
        // Dejamos el perfil ya en cache porque lo primero que hace el front al entrar es pedirlo
        cacheUserResponse(userAdmin);

        return LoginAdminResponseDTO.fromAdmin(userAdmin, token,
                refreshTokenService.issue(userAdmin.getId(), "ADMIN"));
    }

    /**
     * Crea la cuenta SIN verificar y manda el enlace al correo. No inicia sesion: token y
     * refreshToken van en null hasta que verifique y haga login.
     */
    @Transactional
    public LoginAdminResponseDTO register(RegisterAdminRequestDTO registerAdminRequestDTO) {
        validateRegisterRequest(registerAdminRequestDTO);
        validateUniqueFields(registerAdminRequestDTO.email());

        UserAdmin userAdmin = new UserAdmin();
        userAdmin.setPassword(passwordEncoder.encode(registerAdminRequestDTO.password()));
        userAdmin.setFullName(registerAdminRequestDTO.fullName());
        userAdmin.setEmail(registerAdminRequestDTO.email());
        userAdmin.setPhone(registerAdminRequestDTO.phone());
        userAdmin.setBusinessName(registerAdminRequestDTO.businessName());

        UserAdmin savedUser = userRepository.save(userAdmin);
        emailVerificationService.sendVerification(savedUser.getId(), "ADMIN", savedUser.getEmail(), savedUser.getFullName());
        return LoginAdminResponseDTO.pendingVerification(savedUser);
    }


    // Validador de contraseñas
    private boolean passwordMatches(String rawPassword, UserAdmin userAdmin) {
        // Sacamos la contraseña del admin suministrado por el 2 parámetro
        String storedPassword = userAdmin.getPassword();

        // Verificamos si la contraseña no se ingreso
        if (storedPassword == null || storedPassword.isBlank()) {
            return false;
        }

        // Solo BCrypt. Las contraseñas legacy en texto plano se cifraron en la migración V9;
        // nunca comparar contra el valor guardado tal cual (permitiría entrar pegando el hash).
        return passwordEncoder.matches(rawPassword, storedPassword);
    }

    // Lo que el admin ve de su propio perfil
    private UserResponseDTO toUserResponse(UserAdmin userAdmin) {
        return new UserResponseDTO(
                userAdmin.getId(),
                userAdmin.getFullName(),
                userAdmin.getEmail(),
                userAdmin.getPhone(),
                userAdmin.getProfilePhotoUrl(),
                userAdmin.getBusinessName(),
                userAdmin.getColorTypes(),
                userAdmin.getLatitude(),
                userAdmin.getLongitude(),
                userAdmin.getStoreAddress(),
                userAdmin.isStoreEnabled(),
                userAdmin.isServicesEnabled());
    }

    private void cacheUserResponse(UserAdmin userAdmin) {
        var cache = cacheManager.getCache(CacheConstants.USER_RESPONSE);
        if (cache != null) {
            cache.put(userAdmin.getId(), toUserResponse(userAdmin));
        }
    }

    // Lo que ve un cliente de la tienda: solo datos publicos
    private ClientDescriptionAboutUsersDTO toStoreResponse(UserAdmin userAdmin) {
        return new ClientDescriptionAboutUsersDTO(
                userAdmin.getId(),
                userAdmin.getBusinessName(),
                userAdmin.getProfilePhotoUrl(),
                userAdmin.getLatitude(),
                userAdmin.getLongitude(),
                userAdmin.getStoreAddress());
    }

    // Correo y contraseña obligatorios antes de ir a la BD
    private void validateCredentials(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Email y password son obligatorios");
        }
    }

    private void validateRegisterRequest(RegisterAdminRequestDTO registerAdminRequestDTO) {
        if (registerAdminRequestDTO == null) {
            throw new ResponseStatusException(BAD_REQUEST, "El cuerpo de la solicitud es obligatorio");
        }
        if (registerAdminRequestDTO.password() == null || registerAdminRequestDTO.password().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El password es obligatorio");
        }
        if (registerAdminRequestDTO.fullName() == null || registerAdminRequestDTO.fullName().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El fullName es obligatorio");
        }
        if (registerAdminRequestDTO.email() == null || registerAdminRequestDTO.email().isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "El email es obligatorio");
        }
    }

    private void validateUniqueFields(String email) {
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(CONFLICT, "El email ya esta registrado");
        }
    }
}
