package com.apiproject.config;

/**
 * Nombres de las caches de Spring. Centralizados aca para equivocarnos menos:
 * los @Cacheable/@CacheEvict de los services usan estas constantes y todos apuntan a la misma cache.
 * El tamano y el TTL los pone Caffeine en application.properties, no cada cache.
 */
public final class CacheConstants {
    private CacheConstants() {
    }

    public static final String DASHBOARD = "dashboard";
    public static final String DASHBOARD_CLIENTS = "dashboard-clients";
    public static final String SALES     = "sales";
    public static final String SALE_SUMMARY = "saleSummary";
    public static final String USER_RESPONSE = "users";
    public static final String PRODUCTS_BY_ADMIN = "productsByAdmin";
    public static final String PRODUCTS_WITH_IMAGES_BY_ADMIN = "productsWithImagesByAdmin";
    public static final String PRODUCT_BY_ID = "productById";
    public static final String PRODUCT_BY_NAME = "productByName";
    public static final String PRODUCTS_ACTIVE_WITH_IMAGES = "productsActiveWithImages";
    public static final String PRODUCTS_BY_CATEGORY = "productsByCategory";
    public static final String PRODUCTS_ACTIVE_PAGE = "productsActivePage";
    public static final String PRODUCTS_RELATED = "productsRelated";
    public static final String PRODUCT_ADMIN = "productAdmin";
    public static final String PRODUCT_REVIEWS_BY_PRODUCT = "productReviewsByProduct";
    public static final String PRODUCT_REVIEWS_BY_CLIENT = "productReviewsByClient";
    public static final String PRODUCT_REVIEW_BY_ID = "productReviewById";
    public static final String PRODUCT_REVIEW_SUMMARY = "productReviewSummary";
    public static final String CLIENTS   = "clients";
    public static final String CLIENT_HISTORY = "ClientHistory";
    public static final String CLIENT_RESPONSE = "clientResponse";
    public static final String CLIENT_PROFILE_PHOTO = "clientProfilePhoto";
    public static final String PAYMENT_CARDS = "Payment";
    public static final String CLIENT_DESCRIPTIONS = "clientDescriptions";
    public static final String BEST_CLIENTS = "best_clients";
    public static final String BEST_PRODUCTS = "best_products";
    public static final String CUPONS = "cupons";
    public static final String CUPON_ASSIGNMENTS = "cuponAssignments";
    public static final String CLIENT_CUPONS = "clientCupons";
    /** Rutas OSRM origen(redondeado)->tienda por modo (OsrmClient.route). */
    public static final String STORE_ROUTES = "storeRoutes";
    /** Matrices OSRM origen->varias tiendas por modo (OsrmClient.table). */
    public static final String STORE_ROUTE_TABLES = "storeRouteTables";
    /** Recorridos OSRM /trip (orden optimo por varias tiendas) por modo. */
    public static final String STORE_TRIPS = "storeTrips";
    /** jti de access tokens revocados por logout (true/false). */
    public static final String REVOKED_ACCESS_TOKENS = "revokedAccessTokens";
    /** Estadisticas publicas de confianza; vencen a los diez minutos. */
    public static final String PROFESSIONAL_PLATFORM_STATS = "professionalPlatformStats";
}
