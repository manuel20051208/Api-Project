package com.apiproject.config;

import com.apiproject.security.JwtAuthenticationFilter;
import com.apiproject.security.McpApiKeyAuthenticationFilter;
import com.apiproject.security.OAuth2SuccessHandler;
import com.apiproject.services.admin.McpApiKeyService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

/**
 * Corazon de la seguridad: arma la cadena de filtros, decide que rutas son publicas y que rol
 * necesita cada una, configura CORS y el login con Google. Es el archivo que hay que tocar cuando
 * se agrega un endpoint nuevo y queremos saber quien puede llamarlo.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final OAuth2SuccessHandler oAuth2SuccessHandler;
    private final McpApiKeyService mcpApiKeyService;

    @Value("${cors.allowed-origin}")
    private String URL;

    // Servidor MCP: key maestra opcional del .env (+ admin sobre cuyos datos actua). Las keys de cada
    // admin viven en la tabla mcp_api_keys (POST /api/user/mcp-keys).
    @Value("${app.mcp.api-key:}")
    private String mcpApiKey;
    @Value("${app.mcp.admin-id:#{null}}")
    private Long mcpAdminId;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   ClientRegistrationRepository clientRegistrationRepository) throws Exception {
        http
                // Cross-Site Request Forgery -> Es un tipo de ataque informático.
                .csrf(AbstractHttpConfigurer::disable)
                // Cross-Origin Resource Sharing -> Es una regla de seguridad que aplican los navegadores web.
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                // como se manejaran los datos en la web, stateless para no guardar, session para sí guardar y
                // IF_REQUIRED para guardar durante una petición etc.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(securityContext -> securityContext
                        // el contexto se guarda como atributo de la request HTTP actual,
                        // por lo que persiste durante forwards/includes/errores
                        .securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Token requerido o invalido");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.sendError(HttpServletResponse.SC_FORBIDDEN, "No tienes permisos para este recurso");
                        })
                )
                // sirve para empezar a validar el acceso a cada endpoint dependiendo del role, si esta autenticado
                // o si puede acceder quien quiera
                .authorizeHttpRequests(auth ->
                        auth
                                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                                // El SSE (/api/notification/stream) responde en un dispatch ASYNC: la
                                // peticion original ya paso la autorizacion, el redispatch no trae JWT.
                                .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                                .requestMatchers(
                                        "/swagger-ui/**",
                                        "/v3/api-docs/**",
                                        "/swagger-ui.html",
                                        "/actuator/health",
                                        "/oauth2/**",
                                        "/login/oauth2/**"
                                ).permitAll()
                                .requestMatchers(HttpMethod.POST,
                                        "/api/user/login",
                                        "/api/user/register",
                                        "/api/client/login",
                                        "/api/client/register",
                                        "/api/auth/refresh", // el access token puede estar vencido: se autentica con el refresh
                                        "/api/auth/logout",  // igual: revoca con el refresh aunque el access ya vencio
                                        "/api/auth/forgot-password", // quien olvido la contrasena no tiene sesion
                                        "/api/auth/reset-password",  // se autentica con el token del correo
                                        "/api/auth/oauth2/exchange", // se autentica con el codigo de la redireccion de Google
                                        "/api/auth/verify-email",    // se autentica con el token del correo
                                        "/api/auth/resend-verification" // quien no verifico no puede iniciar sesion
                                ).permitAll()
                                .requestMatchers("/api/auth/logout-all").authenticated()
                                // ===== Servidor MCP: solo con API key (rol MCP, que no sirve para nada mas) =====
                                .requestMatchers("/mcp", "/mcp/**").hasRole(McpApiKeyAuthenticationFilter.ROLE)
                                // Ficha pública de la tienda (el catálogo es público)
                                .requestMatchers(HttpMethod.GET, "/api/client/*/admin").permitAll()
                                // Vendedores cercanos: publico (el cliente manda sus coordenadas, no hay principal)
                                .requestMatchers(HttpMethod.GET,
                                        "/api/stores/nearby",
                                        "/api/stores/*/route",       // ruta por calles (OSRM) a una tienda
                                        "/api/stores/routes/compare", // que tienda queda mas cerca por calles
                                        "/api/stores/routes/trip"     // orden optimo por varias tiendas (TSP)
                                ).permitAll()
                                // Busqueda de productos (semantica + texto) y "lo que busco, cerca de mi": publico
                                .requestMatchers(HttpMethod.GET,
                                        "/api/search/products",
                                        "/api/search/nearby"
                                ).permitAll()
                                // ===== Servicios profesionales (V29: los ofrece el ADMIN) y contrataciones =====
                                // Perfil de servicios del negocio: ADMIN (va antes que el GET publico /api/professionals/*)
                                .requestMatchers("/api/professionals/me", "/api/professionals/me/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.GET,
                                        "/api/professionals/nearby", // "arreglar aire" -> tecnicos cercanos
                                        "/api/professionals/stats",  // confianza global del modulo
                                        "/api/professionals/*",      // ficha publica
                                        "/api/professionals/*/reviews",
                                        "/api/professionals/*/trust"
                                ).permitAll()
                                // Lado profesional de una contratacion: ADMIN
                                .requestMatchers(HttpMethod.GET, "/api/hires/incoming").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/hires/*/accept", "/api/hires/*/reject",
                                        "/api/hires/*/complete").hasRole("ADMIN")
                                // /my es del CLIENT (va antes que /api/hires/*, que tambien la cubriria)
                                .requestMatchers(HttpMethod.GET, "/api/hires/my").hasRole("CLIENT")
                                // Las dos partes: el detalle y cancelar (el servicio valida que sea parte por tipo de cuenta)
                                .requestMatchers(HttpMethod.GET, "/api/hires/*").hasAnyRole("CLIENT", "ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/hires/*/cancel").hasAnyRole("CLIENT", "ADMIN")
                                // Contratar, mis contrataciones y reseñar: CLIENT
                                .requestMatchers("/api/professionals/**", "/api/hires/**").hasRole("CLIENT")
                                // Reindexar embeddings de su catalogo: solo la tienda
                                .requestMatchers(HttpMethod.POST, "/api/search/reindex").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.GET,
                                        "/api/product/search/active-with-images",
                                        "/api/product/search/id/**",
                                        "/api/product/search/category/**",
                                        "/api/product/search/name/**",
                                        "/api/product/activeProducts",
                                        "/api/product/*/admin",
                                        "/api/product/*/related"
                                ).permitAll() // catálogo público: ninguno usa el principal
                                .requestMatchers(HttpMethod.GET, "/api/product-images/**").permitAll()
                                // ===== Reseñas de productos: lectura pública, escritura CLIENT =====
                                // "Mis reseñas" exige sesión porque necesita el cliente del JWT (va primero: gana la primera regla).
                                .requestMatchers(HttpMethod.GET, "/api/product-reviews/my").hasRole("CLIENT")
                                // Público: reseñas de un producto (+ /summary) y una reseña individual.
                                .requestMatchers(HttpMethod.GET,
                                        "/api/product-reviews/product/**",
                                        "/api/product-reviews/*"
                                ).permitAll()
                                .requestMatchers(HttpMethod.PATCH, "/api/user/upload-profile").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/client/upload-profile").hasRole("CLIENT")
                                .requestMatchers(HttpMethod.GET, "/api/client/profile-photo").hasRole("CLIENT")
                                .requestMatchers(HttpMethod.POST, "/api/product-images/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/product-images/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/product-images/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/sale/purchase").hasRole("CLIENT")
                                // Cancelar: ADMIN o CLIENT; la propiedad y la regla de 24 h las valida el service
                                .requestMatchers(HttpMethod.POST, "/api/sale/*/cancel", "/api/sh-sale/*/cancel").hasAnyRole("ADMIN", "CLIENT")
                                .requestMatchers("/api/client/**").hasRole("CLIENT")
                                .requestMatchers(
                                        "/api/user/**",
                                        "/dashboard-controller/**",
                                        "/api/sales-items/**",
                                        "/api/client-show-summary/**",
                                        "/api/rankings/**"
                                ).hasRole("ADMIN")
                                .requestMatchers(HttpMethod.GET,
                                        "/api/product/search",
                                        "/api/product/search/with-images"
                                ).hasRole("ADMIN")
                                .requestMatchers(HttpMethod.POST,
                                        "/api/product/saveProduct",
                                        "/api/product/deleteSafe"
                                ).hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PUT, "/api/product/update/**").hasRole("ADMIN")
                                .requestMatchers("/api/product/**").hasRole("ADMIN")
                                // ===== Reseñas de productos (lectura publica arriba, escritura CLIENT) =====
                                .requestMatchers("/api/product-reviews/**").hasRole("CLIENT")
                                // ===== Favoritos: solo CLIENT (el id sale del JWT) =====
                                .requestMatchers("/api/favorites/**").hasRole("CLIENT")
                                // ===== Notificaciones del admin (SSE + historial) =====
                                // ===== Chat cliente <-> tienda (V30): solo el cliente abre; leer/escribir ambos =====
                                .requestMatchers(HttpMethod.POST, "/api/chat/conversations").hasRole("CLIENT")
                                .requestMatchers("/api/chat/**").hasAnyRole("CLIENT", "ADMIN")
                                .requestMatchers("/api/email-preferences", "/api/email-preferences/**").hasAnyRole("CLIENT", "ADMIN")
                                .requestMatchers("/api/notification/**").hasRole("ADMIN")
                                // ===== Notificaciones del cliente (SSE + historial; el id sale del JWT) =====
                                .requestMatchers("/api/client-notification/**").hasRole("CLIENT")
                                .requestMatchers("/api/sale/**").hasRole("ADMIN")
                                // ===== Cupones (validaciones y "mis cupones" para clientes; gestion solo ADMIN) =====
                                .requestMatchers(HttpMethod.GET,
                                        "/api/cupons/validate",
                                        "/api/cupons/assignments/my",
                                        "/api/sh-cupons/validate",
                                        "/api/sh-cupons/assignments/my",
                                        "/api/services-cupons/validate/**",
                                        "/api/services-cupons/assignments/my"
                                ).authenticated()
                                .requestMatchers(
                                        "/api/cupons/**",
                                        "/api/sh-cupons/**",
                                        "/api/services-cupons/**"
                                ).hasRole("ADMIN")
                                // ===== Servicios ofrecidos =====
                                .requestMatchers(HttpMethod.GET, "/api/services/catalog/*").permitAll() // catálogo público de la tienda
                                .requestMatchers("/api/services/**").hasRole("ADMIN")
                                // ===== Productos de segunda mano =====
                                .requestMatchers(HttpMethod.GET,
                                        "/api/sh-product/search/active",
                                        "/api/sh-product-images/**"
                                ).permitAll()
                                .requestMatchers("/api/sh-product/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/sh-product-images/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/sh-product-images/**").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/sh-product-images/**").hasRole("ADMIN")
                                // ===== Ventas de segunda mano =====
                                .requestMatchers(HttpMethod.POST, "/api/sh-sale/purchase").hasRole("CLIENT")
                                .requestMatchers(HttpMethod.GET, "/api/sh-sale/client").hasRole("CLIENT")
                                .requestMatchers("/api/sh-sale/**").hasRole("ADMIN")
                                // ===== Actuator: health es publico (arriba); metricas solo ADMIN =====
                                .requestMatchers("/actuator/**").hasRole("ADMIN")
                                .anyRequest()
                                .authenticated()
                )
                .oauth2Login(oauth2 ->
                        oauth2
                                // Siempre mostrar el selector de cuentas de Google: sin esto, si el navegador
                                // tiene varias cuentas abiertas Google entra solo con la predeterminada y el
                                // usuario termina logueado con otra cuenta distinta a la que queria.
                                .authorizationEndpoint(endpoint -> endpoint
                                        .authorizationRequestResolver(selectAccountResolver(clientRegistrationRepository)))
                                .successHandler(oAuth2SuccessHandler)
                                .failureHandler((request, response, exception) -> {
                                    String target = UriComponentsBuilder.fromUriString(URL)
                                            .queryParam("error", "google_login_failed")
                                            .queryParam("message", exception.getMessage() != null
                                                    ? exception.getMessage()
                                                    : "Error autenticando con google")
                                            .build()
                                            .encode()
                                            .toUriString();
                                    response.sendRedirect(target);
                                })
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new McpApiKeyAuthenticationFilter(mcpApiKeyService, mcpApiKey, mcpAdminId), JwtAuthenticationFilter.class);

        return http.build();
    }

    /** BCrypt para las contrasenas: el hash es lento a proposito, asi no se pueden probar millones por segundo. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** CORS solo para el origen del front (cors.allowed-origin): el navegador bloquea el resto. */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of(URL));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Origin", "Idempotency-Key"));
        configuration.setExposedHeaders(List.of("Authorization", "Retry-After"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    /** Resolver por defecto de Spring + prompt=select_account en la URL de autorizacion de Google. */
    private static OAuth2AuthorizationRequestResolver selectAccountResolver(ClientRegistrationRepository repository) {
        DefaultOAuth2AuthorizationRequestResolver resolver = new DefaultOAuth2AuthorizationRequestResolver(
                repository, OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
        resolver.setAuthorizationRequestCustomizer(customizer ->
                customizer.additionalParameters(params -> params.put("prompt", "select_account")));
        return resolver;
    }
}
