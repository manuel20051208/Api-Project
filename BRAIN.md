# BRAIN — Cerebro del Proyecto ApiProject

> Este archivo es la fuente de conocimiento sobre **cómo está estructurado y cómo funciona** el proyecto.
> **Protocolo del agente**: antes de buscar en el código o responder preguntas sobre este repo, consulta este archivo. Para preguntas profundas usa también el grafo: `graphify query "<pregunta>"`.

---

## 1. Qué es

API REST de **inventario y ventas** (`ApiJuegoInventario`) para una tienda con:
- **Dos roles**: `ADMIN` (dueño de tienda) y `CLIENT` (comprador).
- Catálogo de productos con **imágenes en Cloudinary**.
- Compra con **tarjetas simuladas**.
- **Dashboard de métricas** y **reportes Excel/PDF** por admin.
- Autenticación **JWT** + **OAuth2 con Google**.
- Caché de cupones y productos, **acotado con Caffeine** (`maximumSize` + TTL, ver §8) (SSE/notificaciones retirado temporalmente; se planea un servicio de notificaciones aparte).

## 2. Stack técnico

| Capa | Tecnología |
|---|---|
| Lenguaje | Java 25 |
| Framework | Spring Boot 4.1.0 (Web MVC, Validation, Data JPA, Security, OAuth2, Cache, Actuator, Flyway starter) |
| Base de datos | PostgreSQL 16 (dialecto PostgreSQL, vistas SQL) |
| Seguridad | JWT (`jjwt 0.13.0`) + OAuth2 Google (dos registrations: `google-admin`, `google-client`) |
| Docs | springdoc OpenAPI (`springdoc-openapi-starter-webmvc-ui 3.1.1` → Swagger UI en `/swagger-ui.html`) |
| Imágenes | Cloudinary (`cloudinary-http45`) |
| Reportes | Apache POI (Excel) + OpenPDF (PDF) vía `ReportServiceFactory` |
| Extras | Lombok, caché (`@EnableCaching`), `spring-boot-properties-migrator` (runtime) |
| Build | Maven (enforcer: **Java 25+**, Maven >= 3.8; perfil `security` con dependency-check) |
| Deploy | Docker multi-stage (Java 25) + **GitHub Actions** (test → imagen GHCR → deploy en EC2/VM). `render.yaml` = segunda opción (nube Render, ya no activo; gitignored, solo local) |

## 3. Estructura de carpetas

```
ApiProject/
├── src/main/java/com/apiproject/
│   ├── ApiProjectApplication.java     # Entry point
│   ├── config/        # SecurityConfig, CloudinaryConfig, SwaggerConfig, CacheConstants, AfterCommit
│   ├── controllers/   # admin/ · client/ · general/
│   ├── services/      # admin/ · client/ · general/ · reportGenerator/
│   ├── repositories/  # admin/ · client/ · general/ · projection/ · reportGenerator/
│   ├── entities/      # admin/ · client/ · general/
│   ├── DTOs/          # Auth/ · Admin/ · Client/ · General/
│   ├── enums/         # Status, FileTypes
│   ├── security/      # JwtService, JwtAuthenticationFilter, AuthenticatedUser, OAuth2SuccessHandler
│   └── exceptions/    # GlobalExceptionHandler, ApiError, ResourceNotFoundException
├── src/main/resources/
│   ├── application.properties         # Datasource, JWT, Flyway, multipart, Cloudinary, OAuth2, Swagger
│   └── db/
│       ├── migration/  # Migraciones FLYWAY (V1__schema_inicial.sql, V2__add_color_config.sql, ...)
│       └── schema.dbml # Modelo visual (diagrama)
├── src/test/java/     # ApiProjectApplicationTests, JwtServiceTest
├── uploads/           # perfiles/ y products/ (local, antes de Cloudinary)
├── graphify-out/      # Knowledge graph (graph.json, GRAPH_REPORT.md) — SOLO LOCAL, no versionado
├── docs/              # Notas Obsidian ([[]]) — SOLO LOCAL, no versionado
├── diagrams/          # Diagramas HTML/SVG versionados (antes en docs/diagrams/)
├── render.yaml        # Blueprint Render (2ª opción) — SOLO LOCAL, no versionado
├── .agents/           # Skills de agentes (PlantUML) — SOLO LOCAL, no versionado
├── docker-compose.yml # Postgres (5433) + app (8080)
├── Dockerfile         # maven (Java 25) build → temurin 25 jre
├── pom.xml            # Dependencias y build
└── AGENTS.md          # Instrucciones para agentes (este protocolo)
```

> Detalle por nota Obsidian en `docs/`: [[Arquitectura del Código]], [[Endpoints API]], [[Esquema de Base de Datos]], [[Configuración]].

## 4. Cómo funciona la aplicación (flujo)

1. **Petición** llega a un `@RestController` (`controllers/`), ruta base `/api/...`.
2. **SecurityConfig** filtra: permite públicos (login/register/Swagger/imágenes), exige `Authorization: Bearer <jwt>` para el resto y valida rol (`CLIENT`/`ADMIN`) por ruta.
3. **JwtAuthenticationFilter** parsea el token → `AuthenticatedUser` se inyecta con `@AuthenticationPrincipal authenticatedUser.id()`.
4. El **controller** delega en un **service** (`services/`), que contiene la lógica de negocio.
5. El **service** usa **repositories** (Spring Data JPA). Las consultas de lectura de ventas/resúmenes van contra **vistas SQL** (ver §7.3) mediante **proyecciones** (`repositories/projection/`).
6. Se devuelve un **DTO** (`DTOs/`) — nunca entidades directamente (salvo legado: `deleteSafe`).
7. Errores controlados por `GlobalExceptionHandler` → `ApiError` (401/402/403/404/5xx).
8. **Imágenes**: suben local a `uploads/` y se publican en Cloudinary (`ProductImageService`).
9. **Reportes**: `ReportServiceFactory` elige `ExcelService` o `PdfService` según `FileTypes`.

## 5. Capas de código (detalle)

### config/
| Clase | Función |
|---|---|
| `SecurityConfig` | Cadena de filtros, CORS (solo `http://localhost:3000`), reglas por ruta/rol, OAuth2 |
| `CloudinaryConfig` | Bean Cloudinary |
| `SwaggerConfig` | OpenAPI |
| `CacheConstants` | Constantes de caché (incluye `CUPONS`, `CUPON_ASSIGNMENTS`, `CLIENT_CUPONS`) |

### controllers/
- **admin/**: `DashboardController` (métricas + excel/pdf), `UserController` (login/register/admin/modify/upload-profile), `ProductImageController` (upload/list/delete imágenes), `ClientsSummaryViewController`, `SalesItemViewController`, `CuponController` (CRUD + validate + assign + **send** cupones), `SecondHandCuponController` (CRUD + validate cupones SH), `ServiceOfferedController` (CRUD servicios), `ServiceCuponController` (CRUD cupones de servicios), `SecondHandProductImageController` (imágenes segunda mano).
- **client/**: `ClientControllers` (login/register/modify/fotos/tarjetas/user-data/history).
- **general/**: `ProductController` (catálogo + CRUD), `ProductReviewController` (reseñas: listar por producto/cliente, resumen de estrellas, crear/editar/borrar), `SaleController` (purchase con `cuponCode` opcional, refresh), `ShProductController` (catálogo + CRUD segunda mano), `ShSaleController` (purchase segunda mano + historiales client/admin).

### services/
- **admin/**: `UserServiceTest`, `DashboardService`, `ProductImageService`, `ClientsSummaryViewService`, `SaleItemViewService`, `ReportServiceFactory`, `CuponService` (CRUD + `resolveForCart`/`redeem`/`registerUsage` + asignación y **send a cliente**), `SecondHandCuponService` (espejo SH), `ServiceOfferedService`, `ServiceCuponService`, `SecondHandProductImageService`.
- **client/**: `ClientService`.
- **general/**: `ProductService`, `ProductReviewService` (CRUD de reseñas + promedio con caché), `SaleService`, `SaleItemService`, `SecondHandProductService`, `ShSaleService`.
- **reportGenerator/**: `ReportService` (interfaz), `ExcelService`, `PdfService`.

### entities/
- **admin/**: `UserAdmin` → tabla `users`; `ProductImage` → `product_image`; `ReportDashboard` (vista `report_view_dashboard`); `Cupon` → `cupons`; `ProductCuponApplied` → `product_cupons_applied`; `CuponUsedByClients` → `cupons_used_by_clients`; `SecondHandCupon` → `secondhand_cupons`; `SecondHandProductCuponsApplied` → `secondhand_product_cupons_applied`; `ShCuponUsedByClients` → `sh_cupons_used_by_clients`; `ServiceCuponUsedByClients` → `services_cupons_used_by_clients`; `SecondHandProductImage` → `secondhand_product_images`; `ServiceOffered` → `services_offered`; `ServiceCupon` → `services_cupon`.
- **client/**: `UserClient` → `clients`; `PaymentCard` → `payment_cards`.
- **general/**: `Product` → `products`; `ProductReviews` → `product_reviews` (reseña 1×cliente×producto, `stars` 1..5); `Sale` → `sales`; `SalesItem` → `sale_items`; `SecondHandProduct` → `secondhand_product`; `ShSale` → `sh_sales`; `ShSalesItem` → `sh_sales_item`.

### repositories/ · projection/
Repos estándar JPA por entidad. **Todas las consultas nuevas usan `nativeQuery = true`** (incluye `FOR UPDATE` para cupones y stock SH). Proyecciones para vistas: `ClientLoginProjection`, `ClientSummaryProjection`, `ClientHistoryProjection`, `DashboardProjection`, `ReportDashboardProjection`, `PaymentCardDetailsProjection`, `SaleItemViewProjection`. Proyecciones nuevas: `CuponAdminProjection` (cupón + productos aplicados agregados con `string_agg`), `CuponUsageProjection` (id+discount de cupón válido), `ShProductCardProjection` (tarjeta SH con owner y primera imagen vía `LATERAL`), `ShSaleHistoryProjection` (historial segunda mano client/admin), `ProductReviewProjection` (reseña + nombre de producto/cliente) y `ProductReviewSummaryProjection` (promedio + total de estrellas). Asignaciones de cupones a clientes: `ProductCuponAssignmentProjection`, `ShProductCuponAssignmentProjection` y `ServiceCuponAssignmentProjection` (tres proyecciones de interfaz; devuelven fila `id, client_id, full_name, email, cupon, discount, cupon_date_limit, producto/servicio` y reemplazaron a los `List<Object[]>` + casteo manual en `CuponService`/`SecondHandCuponService`/`ServiceCuponService`).

### security/
- `JwtService`: firma/valida JWT (clave `JWT_SECRET_KEY`, expiración `JWT_EXPIRATION_MS`, default 900000 = 15 min; el refresh dura 30 días).
- `JwtAuthenticationFilter`: filtra por Bearer token.
- `AuthenticatedUser`: principal con `id()`, `email()`, roles.
- `OAuth2SuccessHandler`: éxito del login Google. Redirige al front con `?token=` (compatibilidad) + `?code=` (V19, canje de un solo uso, 60 s) + `?photo=`.

### enums/
- `Status`: estados de venta/ítem.
- `FileTypes`: `EXCEL`, `PDF`.

### exceptions/
- `GlobalExceptionHandler`, `ApiError`, `ResourceNotFoundException`.

## 6. Endpoints (resumen operativo)

Base `/api` (salvo dashboard). Auth: `Authorization: Bearer <token>`.

| Endpoint | Rol | Uso |
|---|---|---|
| `POST /user/login` | Público | Login admin (`{email, password}`) |
| `POST /user/register` | Público | Registro admin |
| `POST /client/login` | Público | Login cliente |
| `POST /client/register` | Público | Registro cliente |
| `GET /client/{adminId}/admin` | Público | Datos de tienda del admin |
| `GET /user/admin` | ADMIN | Perfil admin |
| `PATCH /user/modify` · `PATCH /user/upload-profile` | ADMIN | Editar / foto |
| `POST /client/payment-cards` | CLIENT | Crear tarjeta |
| `GET /client/payment-cards` | CLIENT | Listar tarjetas |
| `PATCH /client/payment-cards/{cardId}/status?active=` | CLIENT | Activar/desactivar |
| `PATCH /client/modify` · `/upload-profile` · `GET /profile-photo` | CLIENT | Datos / foto |
| `GET /client/user-data` · `GET /client/user-payments` | CLIENT | Datos / historial |
| `GET /product/search*` · `GET /product/activeProducts` | Auth/ADMIN | Catálogo |
| `POST /product/saveProduct` · `POST /product/deleteSafe` · `PUT /product/update/{id}` | ADMIN | CRUD |
| `GET /product/{productId}/admin` | Auth | Admin dueño |
| `POST /product-images/upload/{productId}` · `DELETE /product-images/{imageId}` | ADMIN | Imágenes |
| `GET /product-images/{productId}` | Público | Imágenes de producto |
| `POST /sale/purchase` | CLIENT | Compra (402 si sin tarjeta activa). Header opcional `Idempotency-Key`; 422 llave reusada con otro carrito; 503 + `Retry-After` si no consigue el lock en `app.purchase.lock-timeout-ms` |
| `GET /dashboard-controller/get-data-dashboard` | ADMIN | Métricas |
| `GET /dashboard-controller/excel` · `/pdf` | ADMIN | Reportes |
| `GET /sales-items/show-with-no-restrinction` · `/show-with-limits` · `/client` · `/product/` | ADMIN | Historial ventas |
| `GET /client-show-summary/getNames/{userId}` · `/name/{userId}` · `/email/{userId}` | ADMIN | Resumen clientes |
| `GET /notification/stream` ~~SSE~~ | Retirado (se reemplazará por servicio de notificaciones) |
| `POST/GET/PUT/DELETE /cupons` + `/cupons/my` | ADMIN | CRUD cupones **avanzado** (request: `{cuponCode, cuponDateLimit, discount, quantity, productIds[], startDate?}`); response trae `startDate` y `appliesToAll` |
| `POST /cupons/basic` + `PUT /cupons/basic/{id}` (igual en `/sh-cupons` y `/services-cupons`) | ADMIN | Cupón **básico** (V26): `BasicCouponRequestDTO {cuponCode, startDate, endDate, discount}`; `appliesToAll=true` (toda la tienda, también productos futuros, sin enlaces), `quantity` null, público 1 uso/cliente. `/assign` y `/send` → 409; `PUT /basic/{id}` sobre uno avanzado → 409; el `PUT` avanzado con productos (servicios: cualquier `PUT` avanzado) lo vuelve avanzado. `startDate` futura → "El cupon aun no esta vigente" al validar/comprar |
| `POST /cupons/assign` | ADMIN | Asignar cupón a clientes o a todos (`{cuponId, clientIds[], assignToAll, usageLimit}`; `usageLimit` obligatorio > 0 y ≤ `quantity` del cupón) |
| `POST /cupons/send` | ADMIN | Enviar cupón ya creado a **un** cliente (`{clientId, cuponId, usageLimit}`); crea la asignación cupón×producto×cliente y exige `usageLimit` ≤ `quantity` |
| `GET /cupons/validate?code=&productId=` | Auth | Validar cupón para un producto |
| `POST/GET/PUT/DELETE /sh-cupons` + `validate?code=&productId=` + `GET /sh-cupons/assignments/my` | ADMIN/Auth | Ídem para segunda mano (`shCuponCode`, `shProductIds[]`); `/assignments/my` devuelve los cupones SH del cliente autenticado |
| `POST /services` · `/services/my` · `PUT/DELETE /services/{id}` | ADMIN | CRUD servicios ofrecidos (`{nameOfService, valueOfService, descriptionOfService}`) |
| `GET /services/catalog/{ownerId}?search=` | Auth | Catálogo público de servicios de una tienda |
| `POST/GET/PUT/DELETE /services-cupons` + `GET /services-cupons/validate/{ownerId}?code=` + `GET /services-cupons/{cuponId}/assignments` + `GET /services-cupons/assignments/my` + `POST /services-cupons/send` | ADMIN/Auth | Cupones de servicio (`serviceCuponCode`); asignaciones con usageLimit+usedCount; `/assignments/my` (CLIENT) y `/send` (ADMIN, `{clientId, cuponId, usageLimit}`) |
| `GET /sh-product/search/active?category=&search=` | Público | Catálogo SH (tarjetas con ownerName + primera imagen) |
| `GET /product-reviews/product/{productId}?page=&size=` | Auth | Reseñas paginadas de un producto |
| `GET /product-reviews/product/{productId}/summary` | Auth | Promedio de estrellas + total de reseñas |
| `GET /product-reviews/my?page=&size=` | CLIENT | Reseñas del cliente autenticado |
| `POST /product-reviews` | CLIENT | Crear reseña `{productId, stars, reviews}` (solo si compró el producto, 1 por producto) |
| `PUT /product-reviews/{reviewId}` · `DELETE /product-reviews/{reviewId}` | CLIENT | Editar / borrar su propia reseña |
| `GET /favorites/my?page=&size=` · `GET /favorites/my/ids` | CLIENT | Mis favoritos (V12 `product_favorites`) paginados con primera imagen / solo ids |
| `PUT /favorites/{productId}` · `DELETE /favorites/{productId}` | CLIENT | Marcar (201/204, 404 si inactivo) / quitar favorito, idempotentes |

| `POST /auth/refresh` · `POST /auth/logout` · `POST /auth/logout-all` | publico / publico (revoca con el refreshToken del body, aunque el access haya vencido; siempre 204) / Bearer | V14: refresh token rotado (login/registro devuelven `refreshToken`), logout revoca el JWT por `jti` |

| `GET /notification/stream` (SSE) · `GET /notification?sinceId=` · `/unread-count` · `PATCH /{id}/read` · `/read-all` | ADMIN | V15: notificaciones post-commit de compras (VENTA_NUEVA, CLIENTE_NUEVO, STOCK_BAJO) |

> V13: dashboard, rankings (`productType` NEW/SECOND_HAND), `clients_summary` y reportes Excel/PDF (`sale_type`) unen ventas normales + segunda mano.
> V18 olvidé mi contraseña: `POST /api/auth/forgot-password {email}` (público, siempre 202 con el mismo mensaje; busca el email sin distinguir mayúsculas en admins y clientes, máx. 3 solicitudes/cuenta/15 min) y `POST /api/auth/reset-password {email, code, newPassword}` (público, 204; 400 si el código no sirve — ver V24). Tabla `password_reset_tokens` (solo hash SHA-256, vence en 30 min, un uso; usar uno invalida los demás y cierra las sesiones). Correo AFTER_COMMIT + `@Async` (`PasswordResetMailListener`), SMTP opcional en `services/auth/mail/MailConfig` (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`); sin SMTP no envía (en local `PASSWORD_RESET_LOG_LINK=true` escribe el enlace en el log). Enlace = `PASSWORD_RESET_URL` (default `<front>/reset-password`) `?token=`. `management.health.mail.enabled=false`.

> V19 login con Google + refresh: la redirección trae `?code=`; el front lo canjea en `POST /api/auth/oauth2/exchange {code}` (público) → `{token, refreshToken, accountType, expiresInMs}` (igual que `/refresh`); usado/vencido/inventado = 401. Tabla `oauth2_login_codes` (solo hash SHA-256, TTL `OAUTH2_LOGIN_CODE_TTL_SECONDS`=60, limpieza 3:50 am). Helpers compartidos de tokens opacos en `services/auth/OpaqueTokens`. Cuando el front migre, quitar `?token=` de la URL.

> V31 (2026-12-05) **cupón de servicio al contratar + preferencias de correo**. `HireRequestDTO.cuponCode?` → `ServiceCuponService.resolveForHire` (lock por código+dueño, vigencia, usos, híbrido público/exclusivo, servicio) y `redeemForHire` (quantity −1 + fila en `services_cupons_used_by_clients` con `hire_id`); `restoreForHire` al REJECTED/CANCELLED. `service_hires.service_cupon_id` + `discount_percent`; `HireDTO` + `cuponCode`, `discountPercent`, `finalPrice` (`ServiceHireService.finalPrice`). `usedCount` de servicio = COUNT de filas. Correo: tabla `email_preferences` (PK account_type+account_id, sin fila = todo prendido) + `GET/PUT /api/email-preferences` (CLIENT/ADMIN, `controllers/notification/EmailPreferencesController`, `services/notification/EmailPreferencesService.wants`) consultado por `EventMailListener` (purchases, coupons, cancellations, hires; ADMIN solo hires). Seguridad (verificar/reset) no pasa por ahí.
> V30 (2026-12-05) **chat cliente ↔ tienda** (`controllers/chat/`, `services/chat/ChatService`, `repositories/chat/`, `entities/chat/`, `DTOs/Chat/`, `events/ChatEventListener`). Sin Kafka (VM 1 GB, 1 instancia): Postgres guarda (`chat_conversations` UNIQUE client+admin con `product_id` opcional; `chat_messages` con `sender_role` CLIENT|ADMIN y `read_at`) y la entrega va por SSE `GET /api/chat/stream` (hub en memoria, claves `CHAT:ADMIN|CLIENT:id`) tras el commit: `MESSAGE` a las dos partes, `READ`/`TYPING` a la otra; `data` lleva `type`. `ChatService.Party(id, admin)`: ajeno = 404. Rutas: `POST /api/chat/conversations` = CLIENT; resto de `/api/chat/**` = CLIENT y ADMIN. Detalle en `docs/Endpoints API.md`.

> V27 (2026-12-04) **profesionales independientes + contrataciones + confianza** (`controllers/professional/`, `services/professional/`, `entities/professional/`, `repositories/professional/`, `DTOs/Professional/`). Un profesional = un CLIENT con `professional_profiles` (1 por cliente; lat/lng NOT NULL, `service_radius_km`, `category` en MAYUSCULAS, `skills` separado por comas, `available`, `active` = baja suave) y `professional_services` (entidad `ProfessionalOffering`: title, priceFrom, priceUnit HOUR|JOB|VISIT, max 20 activos). NO es de la tienda (los `services_offered` de tiendas siguen aparte). `ProfessionalController` `/api/professionals`: `GET/PUT/DELETE /me` (PUT = upsert 201/200; `photo` null = conserva la actual, "" = la quita), `PATCH /me/photo` (multipart `photo` -> Cloudinary `profesionales/perfiles`, borra la anterior solo si era de Cloudinary), `/me/services[/{id}]`, publicos `GET /{id}`, `/{id}/reviews` (Page), `/{id}/trust`, `/stats` (`@Cacheable` `professionalPlatformStats`, sin evict: TTL global 10 min), `POST /{profileId}/hires`. `ServiceHireController` `/api/hires`: `/my`, `/incoming`, `/{id}`, `/{id}/accept|reject|complete|cancel|review`. Estados `PENDING->ACCEPTED|REJECTED`, `ACCEPTED->COMPLETED`, `PENDING/ACCEPTED->CANCELLED` (`cancelledBy` CLIENT|PROFESSIONAL); `findLocked` = `FOR UPDATE`; no autocontratarse (400), max 3 PENDING cliente->profesional (lock en la fila de `clients`), no parte = 404, estado malo = 409. Resena verificada (`service_hire_reviews`, UNIQUE hire_id) solo de COMPLETED por quien contrato. Confianza (`ProfessionalTrustService`, una query de subconsultas): promedio, bayesiano (`TrustMath`: prior 4.0 peso 5), distribucion 1..5, tasas aceptacion/finalizacion/cancelacion, mediana de respuesta, recurrentes, `trustScore` 0..100 + badges. Busqueda `GET /api/professionals/nearby` (`ProfessionalSearchController` -> `services/search/NearbyProfessionalSearchService`): `q` opcional (sin texto = todos cerca, relevancia 1, `mode`/`matchedBy` = NEARBY); caja + Haversine sobre perfiles activos, texto (pg_trgm en nombre/titular/categoria/skills/bio/servicios) + vector (`professional_embeddings`, pgvector HNSW, `ProfessionalVectorStoreStatus`) fusionados con `RankFusion`; `rankScore = relevancia/(1+dist/radio) * TrustMath.rankingFactor * 0.85 fuera de su zona * 0.9 no disponible`. Indexado: `ProfessionalContentChangedEvent` -> `ProfessionalEmbeddingListener` (AFTER_COMMIT @Async) -> `ProfessionalEmbeddingIndexer` + backfill. Mapa de productos: `/api/search/nearby` y `/products` aceptan `productType` NEW|SECOND_HAND|ALL y `category`; tiendas traen `totalMatches` y `matchedCategories`; `QueryExpansion` = sinonimos de categoria SOLO en la rama de texto (zapatos->calzado...).
> V28 (2026-12-04) **notificaciones de contrataciones**: `ServiceHireService` publica `AppEvents.HireChanged` (CREATED/ACCEPTED/REJECTED/COMPLETED/CANCELLED/REVIEWED) -> `AppEventNotificationListener.onHireChanged` crea `client_notifications` (las 2 partes son CLIENT; SSE `/api/client-notification/stream`) a la OTRA parte: CONTRATACION_NUEVA y RESENA_RECIBIDA al profesional; CONTRATACION_ACEPTADA/RECHAZADA/COMPLETADA al cliente; CONTRATACION_CANCELADA a quien no cancelo. Correos (`EventMailListener.onHireChanged`, solo verificados): solicitud nueva -> profesional, aceptada -> cliente. `client_notifications.type` paso a VARCHAR(30). `complete` y `review` hacen `@CacheEvict` de `professionalPlatformStats`.
> V29 (2026-12-04) **los servicios profesionales son del ADMIN** (reemplaza lo de V27/V28 sobre quien es el profesional). `users.store_enabled` (default TRUE) / `services_enabled` (default FALSE), CHECK al menos uno; `PATCH /api/user/business-modules` (`UserService.updateBusinessModules`, publica `AppEvents.BusinessModulesChanged` -> `ProfessionalProfileService.onBusinessModulesChanged` prende/apaga `profile.active`). Sin tienda: filtros `store_enabled` en `ProductRepository` (catalogo), `SecondHandProductRepository.findActiveCatalogCards`, `StoreLocatorRepository` y `ProductSearchRepository.cards()`. `professional_profiles.admin_id` UNIQUE (antes client_id; perfiles viejos borrados); foto/telefono/direccion/lat/lng salen de `users` (columnas del perfil eliminadas; `displayName` null = business_name/full_name). `professional_services` eliminada: el catalogo es `services_offered` (+`price_unit`, `active` = baja suave, `created_at`) compartido con `/api/services`; `service_hires.professional_service_id` -> services_offered ON DELETE SET NULL. Seguridad: `/api/professionals/me/**`, `/api/hires/incoming`, `accept|reject|complete` = ADMIN; `/my`, contratar y `review` = CLIENT; `GET /api/hires/{id}` y `cancel` = ambos con `ServiceHireService.Party(id, admin)` (ids CLIENT y ADMIN pueden chocar: el chequeo es por rol). Avisos del negocio (`CONTRATACION_NUEVA`, `RESENA_RECIBIDA`, cancelada por el cliente) -> `notifications` (ADMIN, type VARCHAR(30)); correo de solicitud al email del admin. `GET /api/professionals/me/dashboard?from=&to=` (`ProfessionalDashboardService`: por estado, ingresos = agreed_price completadas, serie diaria, top 5 servicios, trust). Seed: 10 negocios de servicios demo = cuentas ADMIN con store_enabled=false.
> Fix 2026-12-04: Gemini (OpenAI-compatible) omite `"index"` cuando vale 0 y Jackson 3 falla con primitivos ausentes -> `EmbeddingData.index` es `Integer`. En prod el reindexado morio hasta `f6163cd`.
> Fix 2026-12-05: `spring.jackson.mapper.detect-parameter-names=false`. Jackson 3 usaba el `@AllArgsConstructor` de Lombok como creator de entidades `@RequestBody` (`Product`, `SecondHandProduct`...) y un primitivo ausente (`active`) daba 400 en `/api/product/saveProduct` y `/update/{id}`. Ahora: constructor vacio + setters; records igual. Ademas `spring.jackson.deserialization.fail-on-null-for-primitives=false`: primitivo null/ausente = default (false/0) como en Jackson 2 (p. ej. `CuponAssignmentRequestDTO.assignToAll`, respuestas OSRM). Test: `EntityRequestBodyJsonTest`.

> V25 (2026-12-02) **busqueda de productos semantica + texto** (`services/search/`, `repositories/search/`, JdbcTemplate). `GET /api/search/products?q=&limit=` (publico; q 2..200, limit 1..50) → `{query, mode: HYBRID|TEXT, results[ProductSearchHitDTO: productType NEW|SECOND_HAND, productId, name, category, description≤200, price, stock, imageUrl, adminId, businessName, score 0..1, matchedBy SEMANTIC|TEXT|BOTH]}`. `HybridProductSearchEngine`: top 50 por vector (pgvector, coseno, HNSW; con filtro de tiendas = distancia exacta sobre sus productos) + top 50 por texto (pg_trgm `word_similarity`/ILIKE) fusionados con Reciprocal Rank Fusion (K=60, `RankFusion`); la consulta vectorial va en su propia transaccion (REQUIRES_NEW, `SET LOCAL hnsw.ef_search`); vector de la consulta cacheado (Caffeine 1 h). Solo activos; SH ademas con imagen. `GET /api/search/nearby?q=&lat=&lng=&radiusKm=&limit=&productsPerStore=` (publico; hecho por Codex) → tiendas del radio con coincidencias, `rankScore = relevance / (1 + distKm/radio)`, con `phone`, ubicacion y `matchedProducts`. Embeddings: `OpenAiCompatibleEmbeddingClient` (`EMBEDDINGS_BASE_URL/API_KEY/MODEL/DIMENSIONS=768`, lotes, vectores normalizados); sin base-url → mode TEXT. Indexado: evento `ProductContentChangedEvent` AFTER_COMMIT @Async al crear/editar/dar de baja (Product y SH services) + pasada cada `SEARCH_BACKFILL_INTERVAL_MS` (tope 500/corrida) que borra huerfanos; solo re-embebe si cambia `content_hash` (texto+modelo). `POST /api/search/reindex` (ADMIN, async, su catalogo). V25: trigram en products y tabla `product_embeddings` SOLO si el servidor tiene pgvector (si no, WARNING y busqueda solo texto; activar luego con `db/manual/enable_pgvector.sql`; imagen `docker/postgres-pgvector` = alpine + pgvector 0.8.0). CI usa `pgvector/pgvector:pg16`. Test semantico se salta si la base no tiene pgvector.

> V24 (2026-12-02) **código de 6 dígitos en vez de enlace con token** en verificar correo y restablecer contraseña: el click-tracking de Brevo reescribía los enlaces y el token pasaba por su redirector. `verify-email {email, code}`, `reset-password {email, code, newPassword}`; `code` acepta espacios/guion. Solo vale el último código enviado; un código muere a los 5 fallos (`attempts`) y una cuenta no puede fallar más de 10 en 24 h (`services/auth/OneTimeCodes`); el fallo cuenta aunque responda 400 (`noRollbackFor`). `token_hash` = SHA-256(`accountType:userId:code`), ya no UNIQUE. El correo muestra el código grande (`MailTemplates.Content.code`) y el botón abre `<front>/verify-email` o `/reset-password` SIN parámetros. Las referencias a `?token=` y "enlace" de V18/V20 abajo quedan como historia.

> V20 verificacion de email OBLIGATORIA: `users/clients.email_verified` (las cuentas que ya existian quedaron TRUE; las nuevas nacen FALSE). Registro (`/api/user/register`, `/api/client/register`) ya NO inicia sesion: responde los datos con `token`/`refreshToken` en null y manda el enlace. Login con contrasena correcta pero sin verificar = **403** (clave mala sigue 401). `POST /api/auth/verify-email {token}` (publico, 204; 400 si invalido/usado/vencido o si la cuenta ya cambio de correo) y `POST /api/auth/resend-verification {email}` (publico, siempre 202, max 3/cuenta/15 min). Tabla `email_verification_tokens` (hash, `email` al que se mando, TTL `EMAIL_VERIFICATION_TTL_HOURS`=24, limpieza 4:00 am). Enlace = `EMAIL_VERIFICATION_URL` (default `<front>/verify-email`) `?token=`. Cambiar el email en `/modify` lo deja sin verificar y manda enlace (la sesion actual sigue). Google: cuentas nuevas verificadas y las existentes se marcan al entrar (si Google dice `email_verified=false` → 403). Restablecer la contrasena tambien verifica. Correo por `EmailVerificationMailer` (mismo SMTP `MAIL_*` que el reset, `MailConfig.AccountMailSender`). **Sin SMTP en prod nadie nuevo puede entrar.**

> V22 correos HTML de marca + notificaciones del cliente: todos los correos salen por `BrandedMailer` (multipart HTML + texto plano, plantilla `MailTemplates`, escapa todo; marca `MAIL_BRAND_NAME`=BizAdmin y `MAIL_BRAND_COLOR`=#111827, pie con la URL del front). Correos por evento (`EventMailListener`, @Async AFTER_COMMIT, solo a clientes verificados): compra confirmada (resumen), cupon recibido (codigo/descuento/vence) y compra cancelada por la tienda. Cliente: tabla `client_notifications` (COMPRA_CONFIRMADA, CUPON_ASIGNADO, VENTA_CANCELADA) + `/api/client-notification` (CLIENT): `GET /stream` (SSE, data `{id, clientId, tipo, mensaje, leida, timestamp}`), `GET ?sinceId=|beforeId=&limit=`, `/unread-count`, `PATCH /{id}/read`, `/read-all` — igual que el admin. Admin, tipos nuevos: RESENA_NUEVA, VENTA_CANCELADA (cuando cancela el cliente) y CUPON_POR_VENCER (diario 9:00, cupones que vencen en 3 dias). Eventos en `events/AppEvents` (CouponAssigned, SaleCancelled, ReviewCreated) → `AppEventNotificationListener` (REQUIRES_NEW, nunca relanza). `NotificationStreamHub` ahora separa admins/clientes por clave.

> Servidor MCP (2026-12-02, rama `feat/mcp-server`): Spring AI 2.0.1 (`spring-ai-bom` + `spring-ai-starter-mcp-server-webmvc`), Streamable HTTP en `POST /mcp`, nombre `bizadmin-mcp`. Auth `X-API-Key` en `security/McpApiKeyAuthenticationFilter` (NO @Component; lo crea `SecurityConfig`) → principal rol `MCP` (no ADMIN) con `id` = admin dueño. Keys: tabla `mcp_api_keys` (V23; solo SHA-256 hex, `key_prefix`, `last_used_at` cada ≥5 min, `revoked_at`), formato `bz_`+base64url(32 bytes)=46 chars; gestión ADMIN en `McpApiKeyController` `/api/user/mcp-keys` (`POST {name}` → 201 con `key` UNA vez, máx 10 activas=409; `GET` activas sin key; `DELETE /{id}` 204 idempotente, 404 si ajena). Key maestra opcional `MCP_API_KEY`+`MCP_ADMIN_ID` (.env). Tools `mcp/SalesMcpTools` (`@McpTool`, solo lectura, admin del SecurityContext: en servlet la tool corre en el hilo de la petición): `resumen_ventas`, `mejores_clientes`, `productos_mas_vendidos` (`from`/`to` texto `yyyy-MM-dd`). `@Valid` en body ahora da 400 (`GlobalExceptionHandler`), antes 500.
> Paginacion opcional (2026-12-01, `controllers/support/Paging`): en `/api/sh-product/search/active` y `/my`, `/api/sh-sale/client` y `/admin`, `/api/services/my` y `/catalog/{ownerId}`, `/api/product/search/category/{c}`: sin `page`/`size` = array completo (compatibilidad); con alguno = Page via_dto (`content`, `page.totalElements`...), `page` base 0, `size` 1..100 (default 20), fuera de rango 400. Catalogo publico (normal, categoria, relacionados y SH) = solo activos con al menos una imagen.
> Puerto local: `PORT=8081` en `.env` (dos backends en paralelo); en Docker la app sigue en el 8080 interno → host 8081.
> V17 geolocalización: `users.latitude/longitude` (NUMERIC(9,6), ambas o ninguna) + `store_address`. Admin: `PUT /api/user/location` `{latitude, longitude, address?}` / `DELETE /api/user/location`. Público: `GET /api/stores/nearby?lat=&lng=&radiusKm=(10, máx 100)&limit=(20, máx 50)` → `[{adminId, businessName, photo, address, latitude, longitude, distanceKm, activeProducts}]` por distancia (Haversine en SQL + prefiltro por caja con `idx_users_location`; sin PostGIS). `UserResponseDTO` y la ficha `/api/client/{id}/admin` traen `latitude, longitude, address`.
> Rutas OSRM (2026-12-02): `GET /api/stores/{adminId}/route?lat=&lng=&mode=driving|walking|cycling` (distancia/tiempo por calles + `geometry` GeoJSON `[lng,lat]`; 404/422/503) y `GET /api/stores/routes/compare?lat=&lng=&adminIds=|radiusKm=&limit=&mode=` (ranking por tiempo, una llamada a `/table`; OSRM caído → `routesAvailable:false` y orden por línea recta). Código: `services/general/StoreRouteService` + `services/general/routing/OsrmClient` (RestClient propio, cache `storeRoutes`/`storeRouteTables`, origen redondeado a 4 decimales). Config `OSRM_{DRIVING,WALKING,CYCLING}_URL` (default FOSSGIS público). `GET /api/stores/routes/trip?lat=&lng=&adminIds=(1..12)&roundTrip=&endAdminId=&mode=` → orden óptimo por varias tiendas (TSP, OSRM `/trip`), paradas con tramo y acumulado, `returnLeg`, geometría; 404 lista tiendas sin ubicación.
> V16: `view_of_sales` (`/api/sales-items/*`) y `view_of_client_history` (`/client/user-payments`) también unen segunda mano; columna nueva `saleType` (`NEW`/`SECOND_HAND`) porque los ids de ítem/venta chocan entre tablas.
> Rango de fechas: `get-data-dashboard`, `excel`, `pdf`, `/api/rankings/best-clients|best-products` aceptan `from`/`to` opcionales (`yyyy-MM-dd`, inclusivos; `from > to` = 400; helper `services/admin/MetricsDateRange`). Sin parámetros: dashboard = 1-ene del año en curso..hoy; rankings = materializadas (histórico); reportes = todo. Con rango, rankings consultan en vivo las tablas.
| `GET /sh-product/my` · `GET /sh-product/{id}` | ADMIN | Productos SH propios |
| `POST /sh-product/saveShProduct` · `/deleteSafe` · `PUT /update/{id}` | ADMIN | CRUD SH (body `ShProductRequestDTO`; response DTO) |
| `POST /sh-product-images/upload/{productId}` · `GET /{productId}` · `DELETE /{imageId}` | ADMIN/Público | Imágenes SH (Cloudinary folder `secondhand`) |
| `POST /sh-sale/purchase` | CLIENT | Compra SH (request `{clientId, items[{productId, quantity}], cuponCode?}`) |
| `GET /sh-sale/client` | CLIENT | Historial compras SH |
| `GET /sh-sale/admin?clientId=` | ADMIN | Historial ventas SH |

### Payloads clave (resumen)

**Login/Registro** → response con `{ id, fullName, email, phone, businessName|address, photo, accountType, token, message }`.
**Tarjeta** request: `{ cardHolderName, brand, lastFour, active }` → response `{ id, clientId, cardHolderName, brand, lastFour, active, createdAt }`.
**Compra** request:
```json
{ "clientId": 1, "items": [ { "productId": 10, "quantity": 2 } ] }
```
response: `{ saleId, saleIds, clientId, totalAmount, createdAt, items:[{ productId, productName, quantity, unitPrice, subtotal }] }`.
**Producto** response: `{ id, name, price, stock, category, description, active, userAdminId, images:[{ id, fileName, displayOrder, url }] }`.
**Dashboard**: `{ totalSales, totalProducts, totalClients, monthlyData:[{ monthName, monthlyTotal, numberOfProducts, countClients, year }], showLatestSales, from, to }` (la query va sobre las tablas con el rango, no sobre `view_of_dashboard`).

> Payloads completos de cada endpoint en `docs/Endpoints API.md` y `API_FRONTEND_CONSUMPTION.txt`.

### Reglas de seguridad (resumen)
- Públicos: Swagger, `/actuator/health`, `/oauth2/**`, login/register, `GET /api/product-images/**`, `GET /api/user/{id}/admin`.
- `/api/client/**` → CLIENT. `/api/user/**`, `/dashboard-controller/**`, `/api/sales-items/**`, `/api/client-show-summary/**`, `/api/cupons/**`, `/api/sh-cupons/**`, `/api/services/**`, `/api/services-cupons/**`, `/api/sh-product/**`, `/api/sh-sale/**` → ADMIN (salvo excepciones listadas antes).
- Validaciones de cupones (`/cupons/validate`, `/sh-cupons/validate`, `/services/catalog/*`, `/services-cupons/validate/*`), `*/assignments/my` de cupones y `/sh-product/search/active` → autenticado. `/sh-sale/purchase` y `/sh-sale/client` → CLIENT. `GET /sh-product-images/**` → público; POST/DELETE → ADMIN.
- Catálogo de lectura → autenticado. Escritura de productos/imágenes → ADMIN.
- `POST /api/sale/purchase` → CLIENT; resto `/api/sale/**` → ADMIN.
- CORS: solo `http://localhost:3000`.
- `/mcp`, `/mcp/**` → rol `MCP` (solo API key `X-API-Key`, ver abajo); el JWT no entra ahí y la key no sirve fuera de `/mcp`.

## 7. Base de datos (PostgreSQL)

El esquema se gestiona con **Flyway** (única fuente de verdad): migraciones versionadas en `src/main/resources/db/migration/` (V1__schema_inicial.sql = tablas+índices+vistas; V2__add_color_config.sql = enum `color_types` + `color_config` en `users`/`clients`; V4__add_discount_and_coupon_on_sales.sql = `discount`+`cupon_id` FK en `sales`/`sh_sales`, `usage_limit` en tablas de asignación de cupones, recrea `view_of_client_history`; V5__add_discount_columns_to_clients_summary.sql = `clients_summary` con `total_discount` + `total_spent_discount`; V6__rebuild_client_history_from_sales.sql = `view_of_client_history` desde `sales` con `subtotal`, `total_amount` real, `discount` y `cupon_code`; V7__add_usage_count_on_cupons_used.sql = `usage_count` en `cupons_used_by_clients`/`sh_cupons_used_by_clients` (contador acumulado) + tabla espejo `services_cupons_used_by_clients`; V8__add_product_reviews.sql = tabla `product_reviews` (1 reseña por cliente×producto, `stars` 1..5, FK CASCADE a `products`/`clients` + índices por producto/cliente y fecha); V9__hash_legacy_plaintext_passwords.sql = `CREATE EXTENSION pgcrypto` + cifra con bcrypt las contraseñas legacy en texto plano de `users`/`clients` (el login ya solo valida con BCrypt, sin fallback)). Modelo visual en `db/schema.dbml` (solo referencia, no ejecutable).

- `spring.jpa.hibernate.ddl-auto=validate` — Hibernate solo valida; cualquier cambio se hace con una migración nueva (nunca tocar migraciones ya aplicadas).
- En BD ya existente (p.ej. la de Render): `baseline-on-migrate=true` + `baseline-version=0` hace que Flyway cree `flyway_schema_history` y ejecute **todas** las migraciones pendientes (V1 es idempotente/no destructivo).

### 7.1 Tablas
| Tabla | Notas |
|---|---|
| `users` | Admin. `UNIQUE(email)` |
| `clients` | Cliente. `UNIQUE(username)`, `UNIQUE(email)` |
| `payment_cards` | FK `clients` CASCADE; `CHECK last_four ~ '^[0-9]{4}$'` |
| `products` | FK `users` SET NULL; `active` bool |
| `product_image` | FK `products` CASCADE; `UNIQUE(product_id, display_order)` |
| `sales` | FKs `clients`/`users` SET NULL; `total_amount NUMERIC(10,2)` |
| `sale_items` | FKs `sales` CASCADE; `state IN ('COMPLETED','HANGING','CANCELLED')`, `quantity > 0` |
| `cupons` | Cupón por % de descuento; FK `users`; `quantity NULL = ilimitado` |
| `product_cupons_applied` | N:M `cupons`↔`products`, UNIQUE(cupons_id, product_id) |
| `cupons_used_by_clients` | Uso real: FK `clients`, `sales`, `cupons`; 1 fila por compra con cupón; `usage_count` acumulado (1..N) por cupón+cliente desde V7 |
| `services_cupons_used_by_clients` | Espejo de usos de cupones de servicio (V7): FK `clients`, `services_cupon`; `usage_count` acumulado |
| `secondhand_product` | Espejo de products + `time_of_use TIMESTAMP`, `level_of_secondhand_product BIGINT` |
| `secondhand_product_images` | Como product_image + `url TEXT` y `user_id` (paridad con la tabla real) |
| `secondhand_cupons` | Igual que cupons pero `sh_cupon_code`; aplica a productos SH |
| `secondhand_product_cupons_applied` | N:M SH; UNIQUE(sh_cupons_id, sh_product_id) |
| `sh_cupons_used_by_clients` | **FKs corregidas vs DBML**: apuntan a `sh_sales` y `secondhand_cupons` |
| `sh_sales` / `sh_sales_item` | Espejo de sales/sale_items (una venta por producto, items COMPLETED) |
| `professional_profiles` · `service_hires` · `service_hire_reviews` · `professional_embeddings` | V27/V29: perfil de servicios de un ADMIN (`admin_id`), contrataciones (servicio = `services_offered`), resenas verificadas y su vector (pgvector) |
| `services_offered` | Servicio de tienda: `name_of_service(40)`, `value_of_service`, `description_of_service(255)` |
| `services_cupon` | Columna renombrada vs DBML (`sh_cupon_code` → `service_cupon_code`) |

### 7.2 Relaciones
- `users` 1—N `products`; `products` 1—N `product_image` (cascade) y `sale_items`
- `clients` 1—N `payment_cards` (cascade), `sales`, `sale_items`
- `sales` 1—N `sale_items` (cascade)

### 7.3 Vistas SQL (claves del "cómo funciona")
| Vista | Para qué |
|---|---|
| `view_of_sales` | Historial de ventas (`sales-items/*`), normal + SH con `sale_type` (V16) |
| `view_of_dashboard` | Métricas mensuales del año en curso (dashboard) |
| `clients_summary` | Resumen de clientes (`client-show-summary/*`, dashboard) |
| `view_of_client_history` | Historial de compras del cliente (`/client/user-payments`), normal + SH con `sale_type` (V16) |
| `report_view_dashboard` | Datos de reportes Excel/PDF |

Índices optimizados: `idx_sale_items_client_date` y `idx_sale_items_product_date` para paginación por cliente/producto + fecha.

## 8. Configuración

- `application.properties` es la única fuente de config (sin perfiles adicionales versionados).
- **Dev local**: `spring.config.import=optional:file:./.env[.properties]` carga el `.env` de la raíz (sin spring-dotenv). En Docker/CI/VM el archivo no existe y la línea se ignora (`optional:`), ahí las variables llegan inyectadas por entorno.
- Datasource: `jdbc:postgresql://localhost:5432/apiproject` (en contenedor se inyecta `DB_URL`); JPA `show-sql`/`format_sql` = `${JPA_SHOW_SQL:false}` (apagado en prod; en local `JPA_SHOW_SQL=true` en `.env`) + batch 50 + **`ddl-auto=validate`**; **Flyway** (`locations=classpath:db/migration`, `baseline-on-migrate=true`, `baseline-version=0`); multipart 30MB, OAuth2 Google (admin/client), Swagger on. Pool Hikari acotado (`maximum-pool-size=6`, `minimum-idle=2`) por la VM de 1 GB.
- **Caché acotado**: `spring.cache.type=caffeine` + `spring.cache.caffeine.spec=maximumSize=100,expireAfterWrite=10m`. Sin esto Spring usaba `ConcurrentMapCacheManager` (sin límite ni expiración) y las keys paginadas (historial, dashboard, ventas) crecían hasta llenar la RAM del contenedor.
- **Invalidar tras el commit** (2026-12-05): compra normal/SH y cancelaciones NO usan `@CacheEvict` (corría antes del commit y una lectura en esa ventana re-cacheaba datos viejos 10 min). Usan `SalesCacheInvalidator.clearSalesCachesAfterCommit()` (historial, dashboard, sales, saleSummary, best_*) y `ProductService.refreshCachesAfterStockChange` difiere sus put/evict con `config/AfterCommit.run(...)` (afterCommit; nada si hay rollback). `MaterializedViewRefreshService` limpia `best_clients`/`best_products` tras cada `REFRESH`. Código limpio: imports, sin nombres calificados en el código.
- Variables de entorno (locales: las toma del `.env` importado; en CI y VM se inyectan directo): `DB_URL` (`DB_HOST`+`DB_PORT`+`DB_NAME`), `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET_KEY`, `JWT_EXPIRATION_MS`, `CLOUDINARY_CLOUD_NAME/API_KEY/API_SECRET`, `GOOGLE_CLIENT_ID/SECRET`, `URL_FOR_REQUESTING_AND_RESPONSIVES` (CORS), `DB_SSLMODE`. (`BASIC_AUTH_USERNAME/PASSWORD` ya no se leen: `spring.security.user.*` se eliminó porque httpBasic/formLogin están deshabilitados.)

## 9. Docker

- **docker-compose**: `db` postgres:16-alpine en `5433:5432` + `app` en `8080` (espera healthcheck de la DB, env desde `.env`). El esquema lo crea **Flyway** al arrancar la app (ya no hay initdb.d ni entrypoint con SQL). **Límites de RAM** para VM de 1 GB: `app` 576m (`API_MEM_LIMIT`), `db` 160m (`DB_MEM_LIMIT`), `memswap_limit` igual a `mem_limit` (sin swap) y logs `json-file` rotados a 10m×3. Postgres corre con `shared_buffers=32MB`, `max_connections=30`, `work_mem=2MB`, `maintenance_work_mem=32MB`, `effective_cache_size=96MB`.
- **Dockerfile**: build `maven:3-eclipse-temurin-25` (`mvn package -DskipTests`) → runtime `eclipse-temurin:25-jre-alpine`. Las migraciones viajan dentro del jar (`db/migration`). `JAVA_OPTS` = `-XX:InitialRAMPercentage=20 -XX:MaxRAMPercentage=45 -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=40m -XX:TieredStopAtLevel=1 -XX:CICompilerCount=1 -Xss512k -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError` (perfil RAM baja: con `mem_limit=384m` mide ~267 MB al arrancar y ~290 MB de pico con carga; el Metaspace real en arranque es ~105 MB, con 96m el contexto muere).
- **entrypoint.sh**: espera a PostgreSQL, construye `DB_URL` y arranca la app (con comentarios en español).
- **Despliegue real (VM)**: el workflow `.github/workflows/api-project.yml` corre en cada push a `main`: tests (Java 25) → imagen Docker (el JAR lo compila el stage `build` del Dockerfile, no el runner) → GHCR → SSH a la EC2 (`git reset --hard origin/main` + `APP_TAG=<sha> docker compose pull` + `up -d --no-build` + `image prune`): la VM **baja la imagen de GHCR** (`image: ghcr.io/manuel20051208/api-project:${APP_TAG:-latest}`), ya no compila con Maven. En la VM (1 GB) conviven ApiProject y `horizontal-api`: ApiProject publica en **`127.0.0.1:8081`** (el 8080 es de horizontal) y nginx enruta `bizadmin.duckdns.org` → 8081; `API_MEM_LIMIT` por defecto 384m. `render.yaml` es la segunda opción (nube Render; gitignored, solo local) y ya no se usa.

## 10. Tests

- `ApiProjectApplicationTests` — smoke de contexto (requiere Postgres).
- `security/JwtServiceTest` — pruebas del JWT.
- `services/UserServiceTest` — pruebas del UserService.
- **Requisito**: Java 25+ (el enforcer exige `[25,)`; local hay JDK 26). El CI los corre con temurin 25 + Postgres 16 de servicio.

## 11. Convenciones y gotchas

- **DTOs en responses**, pero `deleteSafe` (product y sh-product) acepta **entidades** por form (legado). `saveProduct`/`PUT /product/update/{id}` reciben `ProductRequestDTO` y `saveShProduct`/`PUT /sh-product/update/{id}` reciben `ShProductRequestDTO` (+timeOfUse ISO, levelOfSecondHandProduct Long) desde 2026-12-05. `PATCH /client/modify` recibe `UpdateClientRequestDTO` (fullName/email/phone/address/colorTypes, **sin password**) y la contraseña se cambia solo por `PATCH /client/change-password` (`ChangePasswordRequestDTO {currentPassword, newPassword}`: exige la vigente, mínimo 8, distinta de la actual, 400 si es cuenta Google sin contraseña; responde 204; errores 400 y no 401 para no cerrar la sesión en el front). `PATCH /user/modify` (admin) ya recibe `UpdateAdminRequestDTO` (fullName/email/phone/businessName/colorTypes): valida texto, formato de email y unicidad case-insensitive (`UserRepository.existsByEmailAndIdNot` → 409), guarda el email tal cual (el login lo busca exacto), acepta `phone` 0 (el front lo manda si no hay teléfono) y evicta `clientDescriptions` (ficha pública). `POST /api/sale/sale/refresh` se **eliminó** (2026-11-26): tenía 3 `@RequestBody` (siempre 400) y descontaba stock sin venta ni chequeo de dueño; la venta real es `/purchase` y el ajuste manual de stock es `PUT /api/product/update/{id}`.
- `deleteSafe` es **borrado suave** (pone `active=false`).
- `PurchaseRequestDTO` tiene `clientId`, `userId` (lista, sin uso actual), `items` y `cuponCode` (opcional).
- **Regla de cupones en compra** (normal y SH): si se envía `cuponCode`, el cupón debe estar vigente (`cupon_date_limit`) y tener usos disponibles (`quantity`, `NULL` = ilimitado). El cupón pertenece a un **solo admin** y aplica descuento **únicamente a los productos del carrito de ese admin** que estén vinculados al cupón (`product_cupons_applied`); se **permite carrito multi-vendedor** (los productos de otros admins se cobran completos). `quantity` es el **nº de productos que cubre por compra**; si el carrito trae más elegibles que `quantity`, solo se descuentan los primeros `quantity`. Se bloquea con `FOR UPDATE`, se descuenta 1 uso por compra (`redeem`) y se registra la fila en `*_used_by_clients`. El descuento es un porcentaje sobre cada subtotal elegible.
- **Regla de asignación de cupones** (normal, SH y servicios): el `usageLimit` por cliente no puede superar el `quantity` del cupón (usos definidos al crearlo); si `quantity` es `NULL` (ilimitado) no hay tope. Se valida en asignar (`/assign`), enviar (`/send`) y en las dos ediciones de asignaciones (una / todas) con `CouponUsageLimitValidator` → 400 si se excede.
- **Quién puede usar un cupón al comprar (modelo híbrido, normal y SH, en `resolveForCart`)**: si el cupón **no tiene asignaciones** es **público** (cualquiera con el código, **1 uso por cliente** → 409 `Ya usaste este cupon`); apenas tiene **al menos una asignación** pasa a **exclusivo**: solo los clientes asignados (otro → **403** `Este cupon es exclusivo...`), hasta su `usage_limit` (`NULL` = ilimitado → 409 al agotarse). Se decide con `existsAnyAssignment`/`existsAssignment` (no con `findUsageLimitByClientAndCupon`, que no distingue "sin asignación" de "asignado ilimitado").
- **Listados de ventas del admin** (`SaleItemViewService`): `show-with-no-restrinction?page=&size=` pagina de verdad (`page` base 0, `size` 1..`MAX_PAGE_SIZE`=200, cache `'all-'+userId+'-'+page+'-'+size`); `show-with-limits?sizePage=` también limitado a 1..200 (antes sin tope: `sizePage=1000000` traía todo a memoria).
- **Consultas nuevas siempre native query**; respuestas con DTO o projection (nunca `Object[]` — las asignaciones de cupones usan proyecciones de interfaz). Bloqueos de stock/cupones SH con `FOR UPDATE`.
- **BD real vs migraciones**: en la BD desplegada las FKs de normales `product_cupon_to_a_client` (`fk_product_client_cupon`) y `cupons_used_by_clients` (`fk_used_cupon`) **no tienen `ON DELETE CASCADE`** (constraints legacy de un esquema previo; el V1 sí lo declara). Por eso `CuponService.delete` borra explícitamente asignaciones (`deleteByCuponId`), usos (`CuponUsedByClientsRepository.deleteByCuponId`) y enlaces N:M antes de borrar el cupón. SH y servicios sí cascadean en la BD real.
- **Flyway como única fuente de verdad del esquema**. Nunca editar una migración ya aplicada; añadir una nueva `V<n>__descripcion.sql`. `color_config` en `users`/`clients` es enum nativo `color_types` (`@JdbcTypeCode(SqlTypes.NAMED_ENUM)`).
- Puertos: en **desarrollo local la base es el PostgreSQL 18 nativo de Windows** (`localhost:5432/apiproject`, servicio `postgresql-x64-18` en Manual, se prende con admin; sin Docker para no gastar RAM; sin pgvector → busqueda en modo TEXT). Datos falsos de prueba: `scripts/dev/seed_demo.sql` (5 tiendas en Barranquilla, productos con fotos de picsum, logins `*@demo.local` / `demo1234`). El compose (`db` en `5433`) queda para la VM. API local en `8081`.
- CORS solo para localhost:3000.
- Mantén el grafo **local** actualizado tras cambios de código: `graphify update .` (`graphify-out/` NO se versiona).
- `docs/` y `API_FRONTEND_CONSUMPTION.txt` están **gitignored** (solo local). Los **diagramas** sí se versionan, en `diagrams/` (ver `.gitattributes`).
- El deploy activo es la VM vía GitHub Actions; `render.yaml` es referencia (segunda opción, nube Render; gitignored, solo local).

## 12. Referencias

- Swagger: `http://localhost:8080/swagger-ui.html` · Health: `/actuator/health`
- Notas Obsidian: `docs/` (solo local) · Grafo: `graphify-out/` (solo local; `graphify query/path/explain`) · Diagramas: `diagrams/`
- Frontend: `API_FRONTEND_CONSUMPTION.txt` (solo local)

> 2026-12-04 **Google Maps "Cómo llegar"**: `NearbyStoreDTO`, `NearbyProductStoreDTO` y `StoreRouteDTO` exponen `googleMapsUrl` (metodo derivado `@JsonProperty`, no componente del record) armado por `DTOs/support/GoogleMapsLinks` (sin API key; sin origen = ubicacion del dispositivo; travelmode desde `mode`). El mapa propio (Leaflet + OSRM) no cambia.
