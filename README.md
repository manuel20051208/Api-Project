# BizAdmin API

<img src="assets/readme/banner.svg" width="100%" alt="Ticket de BizAdmin API (bizadmin.duckdns.org, POST /api/sale/purchase): inventario, catálogo, ventas y cupones. Java 25, Spring Boot 4.1, PostgreSQL 16, JWT + OAuth2, Cloudinary, Docker en EC2. Total: un carrito, muchos vendedores.">

BizAdmin ayuda a pequeños negocios a vender desde un catálogo propio y a gestionar inventario, compras, cupones y clientes desde un mismo lugar.
Esta API conecta la tienda con sus compradores y ofrece métricas, reportes, búsqueda de productos y comunicación en tiempo real.

[Demo en vivo](https://application-biz-admin.vercel.app) · [Frontend](https://github.com/manuel20051208/ApplicationBizAdmin) · [API en producción](https://bizadmin.duckdns.org) · [Swagger](https://bizadmin.duckdns.org/swagger-ui/index.html)

>[!NOTE]
Construido con Java 25, Spring Boot 4.1.0 y PostgreSQL 16.

## Lo más destacado

- **Chat cliente ↔ tienda en tiempo real (V30):** cada mensaje se guarda en PostgreSQL y se entrega por SSE después del commit. En una VM de 1 GB con una sola instancia, el flujo `POST → PostgreSQL → evento AFTER_COMMIT → SSE` evita añadir Kafka.
- **Servidor MCP con Spring AI:** expone consultas de ventas de solo lectura para el administrador mediante `POST /mcp`; las API keys se guardan únicamente como hash SHA-256 y cada consulta queda limitada a su tienda.
- **Búsqueda semántica híbrida:** combina pgvector (índice HNSW) y `pg_trgm` con *Reciprocal Rank Fusion* para encontrar productos y profesionales por significado o por texto; si no hay proveedor de embeddings o pgvector, continúa en modo texto.
- **Autenticación y recuperación:** JWT de 15 minutos, refresh token rotativo con detección de reuso (si reaparece uno ya usado se cierran las sesiones), OAuth2 con Google y verificación de correo con códigos de 6 dígitos. Los códigos evitan pasar tokens por los enlaces reescritos por el click-tracking de Brevo.
- **Compras y cupones concurrentes:** bloqueos `SELECT … FOR UPDATE` sobre stock y cupones permiten validar y descontar usos dentro de la compra, evitando carreras entre solicitudes simultáneas.
- **Contratación con descuento y correo configurable (V31):** aplica cupones de servicio al contratar y devuelve el uso si se rechaza o cancela; las preferencias de correo controlan avisos de compras, cupones, cancelaciones y contrataciones sin afectar los mensajes de seguridad.
- **Pruebas con base real:** 269 tests (unitarios y unos 130 de integración con Spring Boot y PostgreSQL); el CI los ejecuta con Java 25 y PostgreSQL 16 de servicio, contra el mismo motor que usa producción.
- **Entrega continua:** GitHub Actions prueba la API, construye la imagen Docker, la publica en GHCR y despliega en EC2 por SSH; la VM descarga la imagen ya construida para ajustarse a su memoria.

## Decisiones técnicas

| Decisión | Por qué | Alternativa descartada |
|---|---|---|
| Chat con PostgreSQL + SSE | Persiste los mensajes y los entrega en tiempo real desde una sola instancia de 1 GB. | Kafka para este despliegue. |
| Eventos `AFTER_COMMIT` | Envía mensajes y actualiza índices cuando la transacción ya quedó confirmada. | Publicar antes de confirmar los datos. |
| Códigos de 6 dígitos para verificar correo y recuperar contraseña | Evitan que el token viaje por el redirector del click-tracking de Brevo. | Enlaces con token. |
| Vistas materializadas para rankings históricos | Sirven las consultas sin rango; con fechas se consultan las tablas en vivo para respetar el filtro. | Calcular siempre el histórico en vivo. |
| Migraciones versionadas con Flyway | Mantienen una única fuente de verdad para el esquema al arrancar la aplicación. | Scripts de inicialización independientes. |
| Paginación opcional en listados existentes | Con `page` o `size` devuelve una página; sin ellos conserva el array que espera el frontend. | Exigir paginación y cambiar el contrato anterior. |

## Funcionalidades

- Autenticación con JWT y OAuth2 mediante Google.
- Roles separados para `ADMIN` y `CLIENT`.
- Registro, login y gestión de perfiles.
- Catálogo de productos con categorías, stock, estado e imágenes.
- Carga de imágenes en Cloudinary.
- Gestión de tarjetas simuladas para clientes.
- Flujo de compra con detalle de productos y totales.
- Historial de compras y ventas.
- Dashboard con ventas, productos, clientes y datos mensuales.
- Notificaciones en tiempo real mediante Server-Sent Events.
- Chat cliente ↔ tienda con mensajes persistidos y entrega en tiempo real por SSE.
- Cupones de servicio al contratar, con devolución del uso al rechazar o cancelar.
- Preferencias de correo para notificaciones de compras, cupones, cancelaciones y contrataciones.
- Servidor MCP con Spring AI y API keys para consultas de ventas de solo lectura.
- Reportes descargables en Excel y PDF.
- Documentación OpenAPI / Swagger.
- **Búsqueda semántica con base de datos vectorial (pgvector)**: productos (nuevos y de segunda mano) y profesionales se buscan por significado, no solo por palabras ("zapatos" encuentra "tenis" o la categoría "Calzado"; "arreglar aire" encuentra técnicos de refrigeración).
- **Mapa**: tiendas y profesionales cercanos (Haversine en SQL) con rutas por calles y orden óptimo de visita sobre el grafo vial de OSRM.
- **Profesionales independientes**: personas que ofrecen sus servicios y son contratadas por los clientes desde la app (solicitud → aceptar/rechazar → completar → reseña verificada).
- **Estadísticas de confianza** de cada profesional y del módulo de servicios (calificación bayesiana, trabajos completados, tasas de aceptación/cancelación, tiempo de respuesta, clientes recurrentes, insignias).

## Arquitectura

<details>
<summary>Mostrar / ocultar</summary>

El proyecto sigue una arquitectura por capas. Cada petición entra por seguridad, pasa por controller → service → repository y vuelve como DTO:

![Diagrama de componentes del backend](diagrams/Componentes/componentes-backend.drawio.svg)

Más diagramas (casos de uso, clases, despliegue y una secuencia por caso de uso) en [Diagramas UML](#diagramas-uml).

### Patrón Factory para reportes

Los endpoints de reportes no dependen directamente de una implementación concreta. `ReportServiceFactory` selecciona la estrategia adecuada según `FileTypes`:

```text
DashboardController
        |
        v
ReportServiceFactory.getService(type)
        |
        +--> ExcelService --> reporte_usuarios.xlsx
        |
        +--> PdfService   --> reporte_usuarios.pdf
```

</details>

## Stack tecnológico

<details>
<summary>Mostrar / ocultar</summary>

| Área | Tecnología |
|---|---|
| Lenguaje | Java 25 |
| Framework | Spring Boot 4.1.0 |
| API | Spring Web MVC |
| Persistencia | Spring Data JPA / Hibernate |
| Base de datos | PostgreSQL 16 |
| Base de datos vectorial | **pgvector** (embeddings de 768 dimensiones, índice HNSW, distancia coseno) |
| Búsqueda de texto | pg_trgm (similitud por trigramas + `ILIKE`) |
| Embeddings | Cualquier API compatible con OpenAI (`/v1/embeddings`: OpenAI, Ollama, Gemini…) |
| Mapa y rutas | Haversine en SQL + OSRM (rutas, matriz de tiempos y TSP sobre el grafo de calles) |
| Seguridad | Spring Security, JWT y OAuth2 Google |
| Imágenes | Cloudinary |
| Excel | Apache POI |
| PDF | OpenPDF |
| Documentación | Springdoc OpenAPI / Swagger UI |
| Contenedores | Docker y Docker Compose |
| Build | Maven Wrapper |

</details>

## Requisitos

<details>
<summary>Mostrar / ocultar</summary>

- Java 25
- Docker Desktop, recomendado para ejecutar la base de datos y la API
- Maven 3.8 o superior si no se usa el wrapper
- Credenciales de Cloudinary y Google OAuth2 para activar esas integraciones

</details>

## Configuración

<details>
<summary>Mostrar / ocultar</summary>

Crea un archivo `.env` en la raíz del proyecto. 
(Para el que este siguiento las instrucciones) No subas este archivo al repositorio.

```env
DB_USERNAME=postgres
DB_PASSWORD=tu_password
DB_URL=jdbc:postgresql://localhost:5433/apiproject

JWT_SECRET_KEY=una_clave_secreta_segura
JWT_EXPIRATION_MS=900000

BASIC_AUTH_USERNAME=admin
BASIC_AUTH_PASSWORD=tu_password_basico

CLOUDINARY_CLOUD_NAME=tu_cloud_name
CLOUDINARY_API_KEY=tu_api_key
CLOUDINARY_API_SECRET=tu_api_secret

GOOGLE_CLIENT_ID=tu_google_client_id
GOOGLE_CLIENT_SECRET=tu_google_client_secret

# Opcional: imprime el SQL de Hibernate en consola (por defecto false; en producción no se define)
JPA_SHOW_SQL=true
```

Para ejecución dentro de Docker Compose, la aplicación utiliza internamente `jdbc:postgresql://db:5432/apiproject`; el puerto `5433` es el puerto publicado para conexiones desde el equipo local.

</details>

## Ejecución con Docker

<details>
<summary>Mostrar / ocultar</summary>

Levantar la base de datos y la API:

```bash
docker compose up --build
```

La API quedará disponible en (el compose publica el contenedor en el puerto **8081** del host,
solo en `127.0.0.1`; se cambia con `API_HOST_PORT`):

- API: http://localhost:8081
- Swagger UI: http://localhost:8081/swagger-ui.html
- Health check: http://localhost:8081/actuator/health
- PostgreSQL desde el host: `localhost:5433`

> Con `mvn spring-boot:run` (sin Docker) la API sigue en `http://localhost:8080`.

Detener los servicios:

```bash
docker compose down
```

### Límites de memoria (VM de 1 GB)

El `docker-compose.yml` acota la RAM de cada contenedor para que la API y Postgres
convivan en una VM de 1 GB sin ahogar al sistema operativo:

| Servicio | Límite por defecto | Variable para cambiarlo |
|---|---|---|
| `app` (API) | `384m` | `API_MEM_LIMIT` |
| `db` (Postgres) | `160m` | `DB_MEM_LIMIT` |

El `Dockerfile` usa un perfil de JVM de RAM baja:

```
-XX:MaxRAMPercentage=45 -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=40m
-XX:TieredStopAtLevel=1 -XX:CICompilerCount=1 -Xss512k -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
```

Heap al 45% del límite, solo compilador C1 (menos RAM a cambio de algo menos de rendimiento
pico), code cache y stacks de hilo chicos. Medido con `mem_limit=384m`: **~267 MB al arrancar
y ~290 MB de pico** con 1200 requests (20 concurrentes), sin OOM. El pool de conexiones está acotado (`spring.datasource.hikari.maximum-pool-size=6`) y el
caché en memoria usa Caffeine con `maximumSize=100,expireAfterWrite=10m`
(antes era un mapa sin límite que podía llenar la RAM). Para cambiarlos sin editar el
compose, agregá en `.env`:

```properties
API_MEM_LIMIT=384m
DB_MEM_LIMIT=160m
```

### Despliegue en producción (VM)

Cada push a `main` corre `.github/workflows/api-project.yml`:

1. **test**: `mvn test` contra un Postgres 16 de servicio (Java 25).
2. **build-docker**: construye la imagen y la sube a GHCR como
   `ghcr.io/manuel20051208/api-project:latest` y `:<sha>`.
3. **deploy-vm**: por SSH a la EC2 → `git reset --hard origin/main` →
   `APP_TAG=<sha> docker compose pull` → `docker compose up -d --no-build` → `docker image prune -f`.

La VM **no compila**: solo baja la imagen ya construida (compilar con Maven dentro de una VM de
1 GB con dos APIs corriendo la dejaba sin memoria). Para hacer rollback se vuelve a levantar con
un `APP_TAG` anterior.

En la VM (1 GB de RAM + 2 GB de swap) conviven dos APIs detrás de nginx:

| Dominio | Puerto local | Servicio |
|---|---|---|
| `bizadmin.duckdns.org` | `127.0.0.1:8081` | ApiProject (este repo) |
| `horizontal-proyect.duckdns.org` | `127.0.0.1:8080` | horizontal-api (otro proyecto) |

Las dos usan el mismo perfil de JVM y `mem_limit=384m`; Postgres de ApiProject, `160m`.

Para eliminar también el volumen local de PostgreSQL:

```bash
docker compose down -v
```

</details>

## Ejecución local

<details>
<summary>Mostrar / ocultar</summary>

Si PostgreSQL ya está disponible y `DB_URL` apunta a la base correcta:

```bash
./mvnw spring-boot:run
```

En Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

Compilar el proyecto:

```bash
./mvnw clean package
```

Ejecutar pruebas:

```bash
./mvnw test
```

El proyecto requiere Java 25 y Maven 3.8 o superior; estas versiones se validan automáticamente durante el build.

</details>

## Endpoints principales

<details>
<summary>Mostrar / ocultar</summary>

La mayoría de rutas protegidas requieren:

```http
Authorization: Bearer <jwt>
```

| Grupo | Endpoint | Rol | Descripción |
|---|---|---|---|
| Auth | `POST /api/user/login` | Público | Login de administrador |
| Auth | `POST /api/client/login` | Público | Login de cliente |
| Productos | `GET /api/product/activeProducts` | Autenticado | Catálogo activo |
| Productos | `POST /api/product/saveProduct` | ADMIN | Crear producto |
| Productos | `PUT /api/product/update/{id}` | ADMIN | Actualizar producto |
| Perfil | `PATCH /api/user/modify` · `PATCH /api/client/modify` | ADMIN · CLIENT | Editar perfil (DTO; no cambia la contraseña) |
| Perfil | `PATCH /api/client/change-password` | CLIENT | Cambiar contraseña exigiendo la actual (`204`; errores `400`) |
| Compra | `POST /api/sale/purchase` | CLIENT | Crear compra |
| Dashboard | `GET /dashboard-controller/get-data-dashboard` | ADMIN | Métricas del dashboard |
| Reportes | `GET /dashboard-controller/excel` | ADMIN | Descargar Excel |
| Reportes | `GET /dashboard-controller/pdf` | ADMIN | Descargar PDF |
| Ventas | `GET /api/sales-items/show-with-limits` | ADMIN | Consultar ventas paginadas |
| Tiempo real | `GET /api/notification/stream` | ADMIN | Stream SSE de notificaciones |
| Búsqueda | `GET /api/search/nearby` | Público | Tiendas cercanas que venden lo buscado (pgvector + texto) |
| Servicios | `GET /api/professionals/nearby` | Público | Profesionales cercanos para lo que necesitas |
| Servicios | `POST /api/professionals/{id}/hires` | CLIENT | Contratar a un profesional |
| Confianza | `GET /api/professionals/stats` | Público | Estadísticas de confianza del módulo de servicios |

La lista completa de endpoints y payloads está en Swagger (y en el archivo local `API_FRONTEND_CONSUMPTION.txt`, que no se versiona).

</details>

## Flujo de compra

<details>
<summary>Mostrar / ocultar</summary>

El endpoint `POST /api/sale/purchase` gestiona la compra completa de un cliente:

1. **Validación**: verifica que el `clientId` del body coincida con el usuario autenticado y que exista una tarjeta activa (402 si no).
2. **Bloqueo de stock**: usa `FOR UPDATE` en las filas de productos para evitar condiciones de carrera entre compras simultáneas.
3. **Descuento de inventario**: valida disponibilidad y estado de cada producto, descuenta stock y calcula subtotales.
4. **Cupón opcional**: si se envía `cuponCode`, resuelve el cupón (con `FOR UPDATE`), valida vigencia, usos y **quién puede usarlo** (ver [Reglas de cupones](#reglas-de-cupones)), y aplica descuento solo a productos elegibles del mismo admin. Soporta carrito multi-vendedor.
5. **Persistencia**: crea una `Sale` + `SaleItem` por producto/admin en lote.
6. **Notificaciones SSE**: envía `VENTA_NUEVA` y `STOCK_BAJO` (si stock ≤ 5) al admin afectado.
7. **Evicción de caché**: limpia las claves de dashboard, ventas y historial del cliente.

![CU-007 Comprar productos](diagrams/Secuencia/cu-007-comprar-productos.svg)

Relacionados: [CU-008 Comprar producto de segunda mano](diagrams/Secuencia/cu-008-comprar-producto-de-segunda-mano.svg) · [CU-009 Aplicar cupón](diagrams/Secuencia/cu-009-aplicar-cupon.svg) · [CU-025 Cancelar venta](diagrams/Secuencia/cu-025-cancelar-venta.svg)

</details>

## Catálogo y búsqueda de productos

<details>
<summary>Mostrar / ocultar</summary>

Los endpoints de lectura de productos usan caché por clave (`@Cacheable`) y devuelven siempre `ProductResponseDTO` con imágenes.

| Endpoint | Descripción | Caché |
|---|---|---|
| `GET /product/activeProducts?sizePage=N` | Catálogo paginado (patrón IDs → imágenes) | `PRODUCTS_ACTIVE_PAGE` |
| `GET /product/search/category/{cat}` | Filtrar por categoría (case-insensitive) | `PRODUCTS_BY_CATEGORY` |
| `GET /product/search/name/{name}` | Buscar por nombre exacto | `PRODUCTS_BY_NAME` |
| `GET /product/search` | Todos los productos de un admin | `PRODUCTS_BY_ADMIN` |
| `GET /product/search/id/{id}` | Producto por ID | `PRODUCTS_BY_ID` |

El endpoint paginado usa un patrón de dos pasos: primero obtiene los IDs con `Pageable` (query ligera), luego carga los productos completos con imágenes en una sola consulta — evita el problema N+1.

Las escrituras (crear, actualizar, borrado suave) invalidan todas las claves de caché de productos.

![CU-003 Consultar catálogo de productos](diagrams/Secuencia/cu-003-consultar-catalogo-de-productos.svg)

Relacionado: [CU-004 Consultar catálogo de segunda mano](diagrams/Secuencia/cu-004-consultar-catalogo-de-segunda-mano.svg)

</details>

## Búsqueda semántica con base de datos vectorial (pgvector)

<details>
<summary>Mostrar / ocultar</summary>

La búsqueda de **productos** (nuevos y de segunda mano) y de **profesionales** usa PostgreSQL como **base de datos vectorial** con la extensión [pgvector](https://github.com/pgvector/pgvector): cada producto y cada perfil profesional se convierte en un *embedding* (vector de 768 números que representa su significado) y se guarda en `product_embeddings` / `professional_embeddings` con un índice **HNSW** por distancia coseno. Así "zapatos" encuentra "tenis de running" y "arreglar aire" encuentra a un "técnico en refrigeración", aunque no compartan palabras.

```text
consulta ("arreglar aire")
   ├─► embedding de la consulta (API compatible con OpenAI, cacheado 1 h)
   │      └─► pgvector: vecinos más cercanos por coseno (HNSW)  ─┐
   └─► pg_trgm: coincidencia de palabras y errores de tipeo ─────┤
                                                                 ▼
                         Reciprocal Rank Fusion (relevancia 0..1, matchedBy SEMANTIC | TEXT | BOTH)
                                                                 ▼
                  geolocalización (caja + Haversine en SQL) + confianza → ranking final
```

- **Híbrida**: el resultado vectorial se fusiona con la búsqueda de texto (`pg_trgm`) usando *Reciprocal Rank Fusion*; sin pgvector o sin proveedor de embeddings degrada a solo texto (`mode: "TEXT"`) sin romper nada.
- **Indexado incremental**: al crear/editar/dar de baja un producto o un perfil se publica un evento y, después del commit, se recalcula su vector solo si cambió el texto (`content_hash`); una pasada periódica rellena lo pendiente y borra huérfanos.
- **Proveedor intercambiable**: cualquier API con el formato `/v1/embeddings` de OpenAI (OpenAI, Gemini, Ollama, Mistral…) con variables `EMBEDDINGS_*`.
- **Sin pgvector** (p. ej. PostgreSQL local): la migración no falla, deja un aviso y se activa después con `db/manual/enable_pgvector.sql`.

> pgvector se usa para **buscar por significado**. El **mapa** es otra pieza: la cercanía se calcula con Haversine en SQL y las rutas por calles, la comparación de tiendas y el orden óptimo de visita (TSP) salen del **grafo vial de OSRM**.

| Endpoint | Qué hace |
|---|---|
| `GET /api/search/products?q=&limit=&productType=&category=` | Productos por significado + texto (`productType` = `NEW` \| `SECOND_HAND` \| `ALL`). |
| `GET /api/search/nearby?q=&lat=&lng=&radiusKm=&productType=&category=` | **Mapa de la tienda**: "zapatos" → tiendas cercanas que venden ese tipo de producto, con `matchedProducts`, `totalMatches` y `matchedCategories`. |
| `GET /api/professionals/nearby?q=&lat=&lng=&radiusKm=&category=&availableOnly=&minRating=` | **Mapa de servicios**: "arreglar aire" → profesionales cercanos que lo hacen, ordenados por relevancia × cercanía × confianza. |

</details>

## Servicios: profesionales independientes y confianza

<details>
<summary>Mostrar / ocultar</summary>

Además de las tiendas, una **persona** puede ofrecer sus servicios (electricista, técnico de aires, plomero…): cualquier cuenta de cliente activa su **perfil profesional** (titular, categoría, habilidades, tarifa, ubicación y radio de trabajo) y publica sus servicios. Otros clientes la encuentran en el mapa y la **contratan desde la app**. Este módulo es independiente de la tienda: en la tienda solo se buscan productos (nuevos o de segunda mano).

**Contratación**: `PENDING → ACCEPTED | REJECTED`, `ACCEPTED → COMPLETED`, `PENDING/ACCEPTED → CANCELLED`, con bloqueo `FOR UPDATE` en cada cambio de estado. Solo una contratación **completada** permite una **reseña verificada** (una por trabajo, la hace quien contrató).

**Estadísticas de confianza** (todas salen de contrataciones reales):

- **Por profesional** (`GET /api/professionals/{id}/trust`): calificación promedio y **bayesiana** (evita que 1 reseña de 5★ gane a 40 de 4,8★), distribución 1–5★, trabajos completados, clientes únicos y recurrentes, tasas de aceptación, finalización y cancelación, mediana del tiempo de respuesta, correo verificado, un **trustScore 0–100** e insignias (`TOP_RATED`, `FAST_RESPONSE`, `RECURRING_CLIENTS`, `EXPERIENCED`…).
- **De la plataforma** (`GET /api/professionals/stats`): profesionales activos y disponibles, trabajos completados (y en los últimos 30 días), calificación media, % de satisfacción (4–5★), tiempo de respuesta, tasa de recontratación y categorías principales.

| Endpoint | Rol | Descripción |
|---|---|---|
| `GET/PUT/DELETE /api/professionals/me` | CLIENT | Mi perfil profesional |
| `POST /api/professionals/me/services` · `PUT/DELETE …/{id}` | CLIENT | Mis servicios |
| `GET /api/professionals/{id}` · `/reviews` · `/trust` | Público | Ficha, reseñas verificadas y confianza |
| `POST /api/professionals/{id}/hires` | CLIENT | Contratar |
| `GET /api/hires/my` · `/incoming` · `/{id}` | CLIENT | Mis contrataciones (como cliente / como profesional) |
| `POST /api/hires/{id}/accept` · `/reject` · `/complete` · `/cancel` · `/review` | CLIENT | Flujo y reseña |

</details>

## Reportes

<details>
<summary>Mostrar / ocultar</summary>

Los reportes consultan la vista SQL `report_view_dashboard` y comparten la interfaz `ReportService`.

- `ExcelService` genera archivos `.xlsx` usando Apache POI.
- `PdfService` genera archivos `.pdf` usando OpenPDF.
- `ReportServiceFactory` decide qué implementación utilizar.
- Ambos formatos devuelven una respuesta HTTP con `Content-Disposition: attachment`.

<img src="assets/readme/reportes.svg" width="100%" alt="Reportes con patrón Factory: GET /dashboard-controller/excel o /pdf llega a DashboardService.downloadReport, que lee report_view_dashboard y pide a ReportServiceFactory.getService(FileTypes) la implementación: ExcelService (Apache POI) genera reporte_usuarios.xlsx y PdfService (OpenPDF) genera reporte_usuarios.pdf. Ambos responden con Content-Disposition: attachment.">

Secuencia UML del caso de uso: [CU-022 Consultar dashboard y reportes](diagrams/Secuencia/cu-022-consultar-dashboard-y-reportes.svg)

### Reglas de cupones

Aplican igual a cupones normales (`POST /api/sale/purchase`) y de segunda mano
(`POST /api/sh-sale/purchase`). La lógica vive en `CuponService.resolveForCart` y
`SecondHandCuponService.resolveForCart`.

**Modelo híbrido**: el cupón cambia de comportamiento según tenga o no asignaciones a clientes.

| Estado del cupón | Quién lo puede usar | Límite por cliente |
|---|---|---|
| Sin asignaciones → **público** | Cualquier cliente con el código | 1 uso |
| Con al menos una asignación (`/assign`, `/send`) → **exclusivo** | Solo los clientes asignados | `usageLimit` de su asignación (`null` = ilimitado) |

Además, siempre: el cupón debe existir, estar vigente (`cuponDateLimit`) y tener usos
globales (`quantity`), y aplicar al menos a un producto del carrito de su admin.

| Error | Status | `message` |
|---|---|---|
| Cupón exclusivo y el cliente no está asignado | 403 | `Este cupon es exclusivo y no esta asignado a tu cuenta` |
| Cupón público ya usado por el cliente | 409 | `Ya usaste este cupon` |
| Cliente asignado agotó su `usageLimit` | 409 | `El cliente agoto sus usos del cupon` |
| No existe / expirado / sin usos / no aplica al carrito | 409 | `El cupon no existe: …`, `El cupon esta expirado`, `El cupon agoto sus usos`, `El cupon no aplica a ningun producto del carrito de este vendedor` |

Todos los errores salen con el formato `ApiError` (`timestamp`, `status`, `error`, `message`, `path`).
Al asignar, `usageLimit` no puede superar el `quantity` del cupón (400).

</details>

## Base de datos

<details>
<summary>Mostrar / ocultar</summary>

El esquema se versiona con **Flyway** en [src/main/resources/db/migration](src/main/resources/db/migration) (migraciones `V1__…` → `V27__…`; `V9` cifra con bcrypt, vía `pgcrypto`, las contraseñas legacy que hubieran quedado en texto plano) y el modelo visual está en [schema.dbml](src/main/resources/db/schema.dbml). Incluye tablas y vistas para:

- Usuarios administradores.
- Clientes y tarjetas de pago simuladas.
- Productos e imágenes.
- Ventas y elementos de venta.
- Dashboard y reportes.
- Embeddings de búsqueda en **pgvector** (`product_embeddings`, `professional_embeddings`, índice HNSW).
- Profesionales, sus servicios, contrataciones y reseñas verificadas (`professional_profiles`, `professional_services`, `service_hires`, `service_hire_reviews`).

Vistas principales:

- `view_of_sales`
- `view_of_dashboard`
- `clients_summary`
- `view_of_client_history`
- `report_view_dashboard`

</details>

## Estructura del proyecto

<details>
<summary>Mostrar / ocultar</summary>

```text
src/main/java/com/apiproject/
├── config/              Configuración de Spring y seguridad
├── controllers/         Endpoints REST por rol y dominio
├── services/            Lógica de negocio
│   └── reportGenerator/ Generadores Excel y PDF
├── repositories/        Persistencia y proyecciones
├── entities/            Entidades JPA
├── DTOs/                Objetos de entrada y salida
├── security/            JWT, OAuth2 y usuario autenticado
└── exceptions/          Manejo global de errores

src/main/resources/
├── application.properties
└── db/
    ├── migration/       Migraciones Flyway (V1__… → V27__…)
    └── schema.dbml      Modelo visual
```

</details>

## Diagramas UML

<details>
<summary>Mostrar / ocultar</summary>

Generados por script desde `diagrams/_fuente/` leyendo el código (notación OMG UML 2.5.1, editables en draw.io).

### Casos de uso

![Diagrama de casos de uso](diagrams/UML/casos-de-uso.drawio.svg)

Fuente: [casos-de-uso.drawio.xml](diagrams/UML/casos-de-uso.drawio.xml) (se regenera con `python diagrams/_fuente/gen_casos_uso.py`).

### Clases

![Diagrama de clases de las entidades JPA](diagrams/Clases/entidades.drawio.svg)

Fuente: [entidades.xml](diagrams/Clases/entidades.xml) (se regenera con `python diagrams/_fuente/gen_clases.py`).

### Componentes

![Diagrama de componentes del backend](diagrams/Componentes/componentes-backend.drawio.svg)

Fuente: [componentes-backend.xml](diagrams/Componentes/componentes-backend.xml) (se regenera con `python diagrams/_fuente/gen_componentes.py`).

### Despliegue

![Diagrama de despliegue](diagrams/Despliegue/despliegue.drawio.svg)

Fuente: [despliegue.xml](diagrams/Despliegue/despliegue.xml) (se regenera con `python diagrams/_fuente/gen_despliegue.py`).

Para exportar un `.xml` a `.drawio.svg`: `python diagrams/_fuente/exportar_drawio_svg.py <x>.xml <x>.drawio.svg` y después `python diagrams/_fuente/fondo_claro.py`.

### Secuencia

- Diagramas de secuencia por caso de uso (fuente: [secuencia-casos-de-uso.xml](diagrams/_fuente/secuencia-casos-de-uso.xml), se regeneran con `python diagrams/_fuente/gen_secuencia.py --regenerar-xml`):

| Caso de uso | Diagrama de secuencia | Actor |
|---|---|---|
| CU-001 | [Registrar cuenta](diagrams/Secuencia/cu-001-registrar-cuenta.svg) | Visitante |
| CU-002 | [Iniciar sesión](diagrams/Secuencia/cu-002-iniciar-sesion.svg) | Visitante |
| CU-003 | [Consultar catálogo de productos](diagrams/Secuencia/cu-003-consultar-catalogo-de-productos.svg) | Visitante |
| CU-004 | [Consultar catálogo de segunda mano](diagrams/Secuencia/cu-004-consultar-catalogo-de-segunda-mano.svg) | Visitante |
| CU-005 | [Consultar servicios y ficha de la tienda](diagrams/Secuencia/cu-005-consultar-servicios-y-ficha-de-la-tienda.svg) | Visitante |
| CU-006 | [Consultar reseñas de productos](diagrams/Secuencia/cu-006-consultar-resenas-de-productos.svg) | Visitante |
| CU-007 | [Comprar productos](diagrams/Secuencia/cu-007-comprar-productos.svg) | Cliente |
| CU-008 | [Comprar producto de segunda mano](diagrams/Secuencia/cu-008-comprar-producto-de-segunda-mano.svg) | Cliente |
| CU-009 | [Aplicar cupón](diagrams/Secuencia/cu-009-aplicar-cupon.svg) | Cliente |
| CU-010 | [Consultar mis cupones](diagrams/Secuencia/cu-010-consultar-mis-cupones.svg) | Cliente |
| CU-011 | [Gestionar reseñas](diagrams/Secuencia/cu-011-gestionar-resenas.svg) | Cliente |
| CU-012 | [Gestionar perfil de cliente](diagrams/Secuencia/cu-012-gestionar-perfil-de-cliente.svg) | Cliente |
| CU-013 | [Gestionar tarjetas de pago](diagrams/Secuencia/cu-013-gestionar-tarjetas-de-pago.svg) | Cliente |
| CU-014 | [Consultar historial de compras](diagrams/Secuencia/cu-014-consultar-historial-de-compras.svg) | Cliente |
| CU-015 | [Gestionar perfil de tienda](diagrams/Secuencia/cu-015-gestionar-perfil-de-tienda.svg) | Administrador |
| CU-016 | [Gestionar productos](diagrams/Secuencia/cu-016-gestionar-productos.svg) | Administrador |
| CU-017 | [Gestionar imágenes de productos](diagrams/Secuencia/cu-017-gestionar-imagenes-de-productos.svg) | Administrador |
| CU-018 | [Gestionar productos de segunda mano](diagrams/Secuencia/cu-018-gestionar-productos-de-segunda-mano.svg) | Administrador |
| CU-019 | [Gestionar servicios ofrecidos](diagrams/Secuencia/cu-019-gestionar-servicios-ofrecidos.svg) | Administrador |
| CU-020 | [Gestionar cupones](diagrams/Secuencia/cu-020-gestionar-cupones.svg) | Administrador |
| CU-021 | [Enviar cupones a clientes](diagrams/Secuencia/cu-021-enviar-cupones-a-clientes.svg) | Administrador |
| CU-022 | [Consultar dashboard y reportes](diagrams/Secuencia/cu-022-consultar-dashboard-y-reportes.svg) | Administrador |
| CU-023 | [Consultar rankings](diagrams/Secuencia/cu-023-consultar-rankings.svg) | Administrador |
| CU-024 | [Consultar ventas y resumen de clientes](diagrams/Secuencia/cu-024-consultar-ventas-y-resumen-de-clientes.svg) | Administrador |
| CU-025 | [Cancelar venta](diagrams/Secuencia/cu-025-cancelar-venta.svg) | Cliente y Administrador |

</details>

## Documentación adicional

<details>
<summary>Mostrar / ocultar</summary>

> Las notas del vault `docs/` son **locales** (no se versionan en GitHub); los diagramas sí están versionados en `diagrams/`.

- [Estructura del proyecto](docs/PROJECT_STRUCTURE.md)
- [Arquitectura del código](docs/Arquitectura%20del%20Código.md)
- [Endpoints de la API](docs/Endpoints%20API.md)
- [Configuración](docs/Configuración.md)
- [Esquema de base de datos](docs/Esquema%20de%20Base%20de%20Datos.md)
- [Diagramas UML](#diagramas-uml): casos de uso, clases, componentes, despliegue y secuencias CU-001 … CU-025

</details>

## Seguridad

<details>
<summary>Mostrar / ocultar</summary>

### Autenticación y autorización

El acceso combina credenciales locales con JWT y OAuth2 de Google; las rutas protegidas resuelven el usuario y su rol desde el token Bearer.

![CU-002 Iniciar sesión](diagrams/Secuencia/cu-002-iniciar-sesion.svg)

Relacionado: [CU-001 Registrar cuenta](diagrams/Secuencia/cu-001-registrar-cuenta.svg)

- Las contraseñas se almacenan y validan **solo** con BCrypt (`passwordEncoder.matches`). No hay comparación en texto plano: antes existía un fallback "legacy" que permitía entrar pegando el hash como contraseña; se eliminó y la migración `V9` cifró las filas antiguas.
- Las rutas se protegen mediante JWT y roles.
- CORS está restringido al frontend local `http://localhost:3000`.
- Las credenciales y secretos se cargan mediante variables de entorno.
- El perfil `security` permite ejecutar OWASP Dependency-Check:

```bash
./mvnw verify -Psecurity
```

</details>

## Roadmap

<details>
<summary>Mostrar / ocultar</summary>

- Filtros avanzados para reportes por fecha, cliente, producto y estado.
- Reportes programados por correo electrónico.
- Generación asíncrona para reportes grandes.
- Historial de reportes generados.
- Alertas de comportamiento anómalo de ventas.
- Exportación adicional a CSV.

</details>

## Otros proyectos

| Proyecto | Qué es | Código |
| --- | --- | --- |
| **Habita** | Gestión de conjuntos residenciales: cuotas, pagos Wompi con webhook firmado, reservas y portería. [Demo](https://my-project-sable-nine.vercel.app) | [Backend](https://github.com/manuel20051208/Habita-Back-End) · [Frontend](https://github.com/manuel20051208/Habita-Front-End) |
| **Biz Admin** | Este proyecto: e-commerce multivendedor. [Demo](https://application-biz-admin.vercel.app/login) | [Backend](https://github.com/manuel20051208/Api-Project) · [Frontend](https://github.com/manuel20051208/ApplicationBizAdmin) |
| **Claude Code skills** | Skills propias: diagramas UML desde el código, draw.io ordenado, gráficos monocromos para README | [Repo](https://github.com/manuel20051208/claude-code-skills) |
| **Portafolio** | Next.js 16 · React 19 · TypeScript | [Repo](https://github.com/manuel20051208/portfolio) |

## Contacto

<p align="left">
  <a href="https://manuel-ramos.vercel.app" title="Portafolio"><img src="https://img.icons8.com/fluency/48/internet.png" width="40" alt="Portafolio"></a>&nbsp;
  <a href="https://www.linkedin.com/in/manuel-ramos-26065723b" title="LinkedIn"><img src="https://img.icons8.com/fluency/48/linkedin.png" width="40" alt="LinkedIn"></a>&nbsp;
  <a href="https://github.com/manuel20051208" title="GitHub"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img.icons8.com/ios-glyphs/48/ffffff/github.png"><img src="https://img.icons8.com/fluency/48/github.png" width="40" alt="GitHub"></picture></a>&nbsp;
  <a href="mailto:manuelramos09544@gmail.com" title="Email"><img src="https://img.icons8.com/fluency/48/gmail-new.png" width="40" alt="Email"></a>&nbsp;
  <a href="https://wa.me/573023600592" title="WhatsApp"><img src="https://img.icons8.com/fluency/48/whatsapp.png" width="40" alt="WhatsApp"></a>&nbsp;
  <a href="https://www.instagram.com/mane_romero08/" title="Instagram"><img src="https://img.icons8.com/fluency/48/instagram-new.png" width="40" alt="Instagram"></a>&nbsp;
  <a href="https://www.facebook.com/manuel.ramosromero.35" title="Facebook"><img src="https://img.icons8.com/fluency/48/facebook-new.png" width="40" alt="Facebook"></a>
</p>

## Estado del proyecto

API en producción e integrada con un frontend web; el desarrollo continúa con mejoras en reportes y análisis de ventas.

## Licencia

Pendiente de definir.
