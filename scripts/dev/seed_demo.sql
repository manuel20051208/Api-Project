-- =====================================================================
-- Datos FALSOS para desarrollo local: 5 tiendas en Barranquilla con ubicacion, telefono,
-- productos nuevos y de segunda mano con imagenes aleatorias, y un cliente de prueba.
-- NUNCA en produccion (no es migracion de Flyway). Idempotente: borra lo anterior de @demo.local.
--
--   psql -h 127.0.0.1 -U postgres -d apiproject -f scripts/dev/seed_demo.sql
--
-- Logins (contrasena demo1234, correos ya verificados):
--   tiendas: deportes@demo.local, cocina@demo.local, ferreteria@demo.local, tecno@demo.local, moda@demo.local
--   cliente: cliente@demo.local
--   negocios de SERVICIOS (cuentas ADMIN, V29): plomero@, electricista@, profe-mate@, ingles@, cuidadora@,
--     paseador@, pintor@, fotografa@, entrenador@, tecnico-pc@ (todos @demo.local)
-- Imagenes: picsum.photos (foto aleatoria pero fija por "seed"; no corresponde al producto).
-- =====================================================================

BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ---------- limpieza de una corrida anterior ----------
DELETE FROM product_image WHERE product_id IN
    (SELECT p.id FROM products p JOIN users u ON u.id = p.id_users WHERE u.email LIKE '%@demo.local');
DELETE FROM products WHERE id_users IN (SELECT id FROM users WHERE email LIKE '%@demo.local');
DELETE FROM secondhand_product_images WHERE product_id IN
    (SELECT s.id FROM secondhand_product s JOIN users u ON u.id = s.id_users WHERE u.email LIKE '%@demo.local');
DELETE FROM secondhand_product WHERE id_users IN (SELECT id FROM users WHERE email LIKE '%@demo.local');
DO $$
BEGIN
    IF to_regclass('public.product_embeddings') IS NOT NULL THEN
        -- vectores de productos que ya no existen (los recalcula el reindexado)
        DELETE FROM product_embeddings e
        WHERE (e.product_type = 'NEW' AND NOT EXISTS (SELECT 1 FROM products p WHERE p.id = e.product_id))
           OR (e.product_type = 'SECOND_HAND' AND NOT EXISTS (SELECT 1 FROM secondhand_product s WHERE s.id = e.product_id));
    END IF;
END $$;
DELETE FROM service_hires WHERE profile_id IN (SELECT p.id FROM professional_profiles p JOIN users u ON u.id = p.admin_id WHERE u.email LIKE '%@demo.local');
DELETE FROM services_offered WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@demo.local');
DELETE FROM users WHERE email LIKE '%@demo.local';
DELETE FROM clients WHERE email LIKE '%@demo.local';

-- ---------- tiendas ----------
INSERT INTO users (full_name, email, password, phone, business_name, profile_photo_url,
                   latitude, longitude, store_address, email_verified)
VALUES
 ('Laura Gomez',   'deportes@demo.local',   crypt('demo1234', gen_salt('bf', 10)), 3001234501, 'Deportes El Prado',
  'https://picsum.photos/seed/deportes-prado/400/400',  10.999000, -74.806000, 'Cra 54 #70-10, El Prado', TRUE),
 ('Andres Ruiz',   'cocina@demo.local',     crypt('demo1234', gen_salt('bf', 10)), 3001234502, 'Casa & Cocina Norte',
  'https://picsum.photos/seed/casa-cocina/400/400',     11.019000, -74.827000, 'Calle 98 #52-30, Riomar', TRUE),
 ('Pedro Diaz',    'ferreteria@demo.local', crypt('demo1234', gen_salt('bf', 10)), 3001234503, 'Ferreteria La 72',
  'https://picsum.photos/seed/ferreteria-72/400/400',   10.994000, -74.800000, 'Calle 72 #43-15', TRUE),
 ('Sofia Herrera', 'tecno@demo.local',      crypt('demo1234', gen_salt('bf', 10)), 3001234504, 'Tecno Usados Centro',
  'https://picsum.photos/seed/tecno-usados/400/400',    10.978000, -74.785000, 'Paseo Bolivar #44-20, Centro', TRUE),
 ('Camila Torres', 'moda@demo.local',       crypt('demo1234', gen_salt('bf', 10)), NULL,       'Moda Viva',
  'https://picsum.photos/seed/moda-viva/400/400',       11.005000, -74.815000, 'Cra 53 #82-40, Alto Prado', TRUE);

INSERT INTO clients (full_name, email, password, phone, address, email_verified)
VALUES ('Cliente Demo', 'cliente@demo.local', crypt('demo1234', gen_salt('bf', 10)), '3009990000',
        'Calle 84 #50-10, Barranquilla', TRUE);

-- ---------- productos nuevos: (tienda, nombre, categoria, descripcion, precio, stock, tema de la foto) ----------
CREATE TEMP TABLE demo_products (store TEXT, name TEXT, category TEXT, description TEXT,
                                 price NUMERIC(12,2), stock INT, photo TEXT) ON COMMIT DROP;
INSERT INTO demo_products VALUES
 ('deportes@demo.local', 'Zapatillas running Aire Pro', 'Calzado', 'Livianas y con amortiguacion para trotar o correr en pista y calle', 289900, 12, 'sneakers'),
 ('deportes@demo.local', 'Tenis de futbol sala Indoor', 'Calzado', 'Suela de goma que no marca, ideales para microfutbol', 189900, 8, 'shoes'),
 ('deportes@demo.local', 'Balon de futbol profesional #5', 'Deportes', 'Cosido a mano, para cancha sintetica y grama', 99900, 20, 'football'),
 ('deportes@demo.local', 'Bicicleta de montana rin 29', 'Ciclismo', 'Cuadro de aluminio, 21 cambios y frenos de disco para trocha', 1450000, 3, 'mountainbike'),
 ('deportes@demo.local', 'Mancuernas ajustables 20 kg', 'Gimnasio', 'Par de pesas para entrenar en casa, discos intercambiables', 349900, 6, 'dumbbells'),
 ('deportes@demo.local', 'Mat de yoga antideslizante', 'Gimnasio', 'Colchoneta de 6 mm para yoga, pilates y estiramientos', 79900, 15, 'yoga'),
 ('cocina@demo.local',   'Licuadora 600W 3 velocidades', 'Electrodomesticos', 'Vaso de vidrio de 1.5 L para jugos, batidos y salsas', 219900, 10, 'blender'),
 ('cocina@demo.local',   'Freidora de aire 4 litros', 'Electrodomesticos', 'Cocina papas y pollo crocantes sin aceite', 399900, 7, 'kitchen'),
 ('cocina@demo.local',   'Juego de ollas antiadherentes x5', 'Cocina', 'Ollas y sarten con tapa de vidrio, aptas para estufa a gas', 259900, 5, 'cookware'),
 ('cocina@demo.local',   'Cafetera de goteo 12 tazas', 'Electrodomesticos', 'Para el tinto de la manana, con jarra termica', 159900, 9, 'coffee'),
 ('cocina@demo.local',   'Set de cuchillos de chef', 'Cocina', 'Acero inoxidable con bloque de madera, 6 piezas', 189900, 4, 'knife'),
 ('ferreteria@demo.local','Taladro percutor 750W', 'Herramientas', 'Para perforar concreto, madera y metal; incluye brocas', 289900, 6, 'drill'),
 ('ferreteria@demo.local','Juego de destornilladores x12', 'Herramientas', 'Puntas planas y de estrella con mango ergonomico', 49900, 25, 'tools'),
 ('ferreteria@demo.local','Pintura blanca para interiores 1 galon', 'Construccion', 'Lavable, secado rapido, rinde 40 m2', 89900, 30, 'paint'),
 ('ferreteria@demo.local','Escalera de aluminio 6 pasos', 'Construccion', 'Liviana y plegable, soporta 120 kg', 239900, 4, 'ladder'),
 ('ferreteria@demo.local','Linterna LED recargable', 'Electricidad', 'Bateria de larga duracion para cortes de luz o camping', 39900, 40, 'flashlight'),
 ('tecno@demo.local',     'Audifonos inalambricos Bluetooth', 'Tecnologia', 'Cancelacion de ruido y 30 horas de bateria', 179900, 14, 'headphones'),
 ('tecno@demo.local',     'Cargador rapido USB-C 25W', 'Tecnologia', 'Carga tu celular en menos de una hora', 59900, 50, 'charger'),
 ('tecno@demo.local',     'Teclado mecanico RGB', 'Computadores', 'Switches azules, ideal para gamers y programadores', 219900, 8, 'keyboard'),
 ('moda@demo.local',      'Camiseta deportiva dry-fit', 'Ropa', 'Tela que absorbe el sudor, para gimnasio o correr', 59900, 30, 'tshirt'),
 ('moda@demo.local',      'Vestido de lino para playa', 'Ropa', 'Fresco y liviano para el calor de la costa', 149900, 10, 'dress'),
 ('moda@demo.local',      'Gafas de sol polarizadas', 'Accesorios', 'Proteccion UV400 con marco liviano', 89900, 18, 'sunglasses'),
 ('moda@demo.local',      'Morral impermeable 25 L', 'Accesorios', 'Para la universidad, el trabajo o un paseo', 129900, 12, 'backpack');

WITH ins AS (
    INSERT INTO products (name, price, stock, category, description, active, id_users)
    SELECT d.name, d.price, d.stock, d.category, d.description, TRUE, u.id
    FROM demo_products d JOIN users u ON u.email = d.store
    RETURNING id, name, id_users
)
INSERT INTO product_image (file_name, url, display_order, product_id, user_id)
SELECT 'demo-' || ins.id || '-' || n || '.jpg',
       'https://picsum.photos/seed/' || d.photo || '-' || ins.id || '-' || n || '/640/480',
       n - 1, ins.id, ins.id_users
FROM ins
JOIN demo_products d ON d.name = ins.name
CROSS JOIN generate_series(1, 2) AS n;   -- 2 fotos por producto

-- ---------- segunda mano (el catalogo publico SH exige al menos una foto) ----------
CREATE TEMP TABLE demo_sh (store TEXT, name TEXT, category TEXT, description TEXT,
                           price NUMERIC(12,2), months INT, level BIGINT, photo TEXT) ON COMMIT DROP;
INSERT INTO demo_sh VALUES
 ('tecno@demo.local',     'iPhone 12 usado 128 GB', 'Celulares', 'Bateria al 86%, sin rayones, con cargador', 1350000, 24, 2, 'iphone'),
 ('tecno@demo.local',     'Portatil Lenovo i5 usado', 'Computadores', '8 GB RAM, SSD 256 GB, ideal para estudiar', 1100000, 30, 3, 'laptop'),
 ('tecno@demo.local',     'PlayStation 4 con dos controles', 'Videojuegos', 'Funciona perfecto, incluye 3 juegos', 950000, 48, 3, 'playstation'),
 ('deportes@demo.local',  'Bicicleta de ruta usada talla M', 'Ciclismo', 'Cuadro de carbono, cambios Shimano, poco uso', 2100000, 18, 2, 'roadbike'),
 ('ferreteria@demo.local','Pulidora angular usada 4 1/2', 'Herramientas', 'Funciona bien, con disco de corte', 120000, 36, 3, 'grinder'),
 ('moda@demo.local',      'Chaqueta de jean usada', 'Ropa', 'Talla M, en buen estado, estilo vintage', 70000, 12, 2, 'jacket');

WITH ins AS (
    INSERT INTO secondhand_product (name, price, stock, category, description, active, time_of_use,
                                    level_of_secondhand_product, id_users)
    SELECT s.name, s.price, 1, s.category, s.description, TRUE,
           now() - make_interval(months => s.months), s.level, u.id
    FROM demo_sh s JOIN users u ON u.email = s.store
    RETURNING id, name, id_users
)
INSERT INTO secondhand_product_images (file_name, url, display_order, product_id, user_id)
SELECT 'demo-sh-' || ins.id || '.jpg',
       'https://picsum.photos/seed/' || s.photo || '-sh-' || ins.id || '/640/480',
       0, ins.id, ins.id_users
FROM ins JOIN demo_sh s ON s.name = ins.name;

-- ---------- negocios de SERVICIOS (V29: cuenta ADMIN con perfil profesional) + servicios + resenas ----------
-- La cuenta pone foto, telefono, direccion y ubicacion; el perfil solo lo del oficio.
-- (cuenta, nombre, titular, bio, categoria, habilidades, anios, tarifa/hora, lat, lng, radio km, disponible)
CREATE TEMP TABLE demo_pros (email TEXT, name TEXT, headline TEXT, bio TEXT, category TEXT, skills TEXT,
                             years SMALLINT, rate NUMERIC, lat NUMERIC, lng NUMERIC, radius NUMERIC, available BOOLEAN);
INSERT INTO demo_pros VALUES
 ('plomero@demo.local', 'Jorge Mendoza', 'Plomero: fugas, destapes e instalaciones',
  'Arreglo fugas de agua, destapo canerias y lavaplatos, instalo sanitarios, duchas y calentadores. Atiendo urgencias el mismo dia.',
  'Hogar', 'plomeria, fugas, destapes, sanitarios, calentadores', 12, 45000, 10.996000, -74.803000, 12, TRUE),
 ('electricista@demo.local', 'Ricardo Pacheco', 'Electricista certificado RETIE',
  'Instalaciones electricas residenciales, tomas, breakers, lamparas y ventiladores de techo. Reviso cortos y bajones de luz.',
  'Hogar', 'electricidad, cableado, tomas, breakers, ventiladores', 15, 50000, 11.010000, -74.820000, 15, TRUE),
 ('profe-mate@demo.local', 'Valentina Rojas', 'Clases de matematicas y fisica para colegio y universidad',
  'Licenciada en matematicas. Preparo para el ICFES, parciales de calculo y algebra. Clases presenciales o a domicilio.',
  'Educacion', 'matematicas, calculo, fisica, ICFES, tutorias', 6, 40000, 11.001000, -74.812000, 8, TRUE),
 ('ingles@demo.local', 'Daniel Castro', 'Profesor de ingles conversacional',
  'Clases de ingles para ninos y adultos, enfocadas en conversacion, entrevistas de trabajo y examenes como el IELTS.',
  'Educacion', 'ingles, idiomas, conversacion, IELTS', 4, 35000, 10.985000, -74.795000, 10, FALSE),
 ('cuidadora@demo.local', 'Marta Ospina', 'Cuidado de adultos mayores y ninos',
  'Enfermera auxiliar. Acompano adultos mayores, administro medicamentos y cuido ninos por horas o turnos de noche.',
  'Cuidado', 'enfermeria, adulto mayor, ninera, primeros auxilios', 10, 20000, 11.015000, -74.830000, 10, TRUE),
 ('paseador@demo.local', 'Felipe Navarro', 'Paseo y cuidado de perros',
  'Saco a pasear a tu perro en grupos pequenos, lo cuido en casa cuando viajas y le doy sus comidas.',
  'Mascotas', 'paseo de perros, cuidado de mascotas, guarderia', 3, 15000, 10.999000, -74.808000, 5, TRUE),
 ('pintor@demo.local', 'Hector Villa', 'Pintura de casas y apartamentos',
  'Pinto interiores y fachadas, resano paredes, quito humedad y aplico estuco. Dejo todo limpio al terminar.',
  'Hogar', 'pintura, estuco, resane, impermeabilizacion', 20, 30000, 10.990000, -74.798000, 20, TRUE),
 ('fotografa@demo.local', 'Natalia Pineda', 'Fotografia de eventos y retratos',
  'Fotografo bodas, quince anos, grados y sesiones de producto para emprendimientos. Entrego las fotos editadas.',
  'Eventos', 'fotografia, bodas, retratos, edicion', 8, 80000, 11.020000, -74.825000, 25, TRUE),
 ('entrenador@demo.local', 'Kevin Arrieta', 'Entrenador personal a domicilio',
  'Rutinas para bajar de peso y ganar masa muscular, en tu casa o en el parque. Incluye plan de alimentacion basico.',
  'Deporte', 'entrenamiento, fitness, perder peso, funcional', 5, 45000, 11.003000, -74.810000, 10, TRUE),
 ('tecnico-pc@demo.local', 'Andrea Barrios', 'Reparacion de computadores y celulares',
  'Formateo, quito virus, cambio pantallas y baterias, instalo programas y recupero archivos. Servicio a domicilio.',
  'Tecnologia', 'reparacion de computadores, celulares, formateo, redes wifi', 7, 40000, 10.979000, -74.787000, 15, TRUE);

INSERT INTO users (full_name, email, password, phone, business_name, profile_photo_url, latitude, longitude,
                   store_address, email_verified, store_enabled, services_enabled)
SELECT name, email, crypt('demo1234', gen_salt('bf', 10)), 3005550000 + row_number() OVER (ORDER BY email),
       name, 'https://picsum.photos/seed/' || split_part(email, '@', 1) || '/400/400', lat, lng,
       'Barranquilla', TRUE, FALSE, TRUE
FROM demo_pros;

INSERT INTO professional_profiles (admin_id, display_name, headline, bio, category, skills, years_experience,
                                   hourly_rate, service_radius_km, available)
SELECT u.id, p.name, p.headline, p.bio, UPPER(p.category), p.skills, p.years, p.rate, p.radius, p.available
FROM demo_pros p JOIN users u ON u.email = p.email;

-- (cuenta, titulo, descripcion, precio desde, unidad): el mismo catalogo de /api/services
INSERT INTO services_offered (user_id, name_of_service, description_of_service, value_of_service, price_unit)
SELECT u.id, s.title, s.description, s.price, s.unit
FROM (VALUES
 ('plomero@demo.local', 'Destape de canerias', 'Lavaplatos, sanitarios y desagues', 60000, 'JOB'),
 ('plomero@demo.local', 'Arreglo de fugas', 'Llaves, tuberias y tanques', 50000, 'VISIT'),
 ('electricista@demo.local', 'Instalacion de ventilador de techo', 'Incluye soporte y conexion', 70000, 'JOB'),
 ('electricista@demo.local', 'Revision electrica', 'Diagnostico de cortos y bajones', 50000, 'VISIT'),
 ('profe-mate@demo.local', 'Clase de calculo', 'Limites, derivadas e integrales', 40000, 'HOUR'),
 ('profe-mate@demo.local', 'Preparacion ICFES', 'Matematicas y ciencias', 45000, 'HOUR'),
 ('ingles@demo.local', 'Clase de ingles', 'Conversacion para adultos', 35000, 'HOUR'),
 ('cuidadora@demo.local', 'Turno de noche', 'Acompanamiento de adulto mayor (12 h)', 120000, 'JOB'),
 ('paseador@demo.local', 'Paseo de 1 hora', 'En grupo de maximo 4 perros', 15000, 'HOUR'),
 ('pintor@demo.local', 'Pintura de habitacion', 'Hasta 12 m2, pintura no incluida', 180000, 'JOB'),
 ('fotografa@demo.local', 'Cubrimiento de evento', '4 horas, 150 fotos editadas', 600000, 'JOB'),
 ('entrenador@demo.local', 'Sesion de entrenamiento', 'Funcional en casa o parque', 45000, 'HOUR'),
 ('tecnico-pc@demo.local', 'Formateo e instalacion', 'Windows, drivers y programas basicos', 80000, 'JOB'),
 ('tecnico-pc@demo.local', 'Cambio de pantalla de celular', 'Repuesto aparte', 50000, 'JOB')
) AS s(email, title, description, price, unit)
JOIN users u ON u.email = s.email;

-- contrataciones COMPLETADAS de cliente@demo.local con su resena (asi salen las estadisticas de confianza)
CREATE TEMP TABLE demo_reviews (email TEXT, rating SMALLINT, comment TEXT, days_ago INT);
INSERT INTO demo_reviews VALUES
 ('plomero@demo.local', 5, 'Llego en una hora y dejo el lavaplatos funcionando.', 20),
 ('plomero@demo.local', 5, 'Muy cumplido y cobro lo acordado.', 6),
 ('electricista@demo.local', 4, 'Buen trabajo, se demoro un poco en llegar.', 15),
 ('profe-mate@demo.local', 5, 'Explica muy claro, pase el parcial de calculo.', 30),
 ('profe-mate@demo.local', 4, 'Buena profe, puntual.', 9),
 ('pintor@demo.local', 3, 'Quedo bien pero dejo manchas en el piso.', 40),
 ('fotografa@demo.local', 5, 'Las fotos del grado quedaron hermosas.', 12),
 ('tecnico-pc@demo.local', 4, 'Me recupero los archivos del portatil.', 3);

WITH hires AS (
    INSERT INTO service_hires (profile_id, client_id, professional_service_id, description, address, agreed_price,
                               status, created_at, responded_at, completed_at)
    SELECT pp.id, cli.id, (SELECT min(so.id) FROM services_offered so WHERE so.user_id = pp.admin_id),
           'Servicio de prueba #' || r.days_ago, 'Calle 84 #50-10, Barranquilla',
           COALESCE(pp.hourly_rate, 50000), 'COMPLETED',
           now() - make_interval(days => r.days_ago + 2), now() - make_interval(days => r.days_ago + 1),
           now() - make_interval(days => r.days_ago)
    FROM demo_reviews r
    JOIN users pc ON pc.email = r.email
    JOIN professional_profiles pp ON pp.admin_id = pc.id
    CROSS JOIN (SELECT id FROM clients WHERE email = 'cliente@demo.local') cli
    RETURNING id, profile_id, client_id, completed_at
)
INSERT INTO service_hire_reviews (hire_id, profile_id, client_id, rating, comment, created_at)
SELECT h.id, h.profile_id, h.client_id, r.rating, r.comment, h.completed_at + interval '1 hour'
FROM hires h
JOIN professional_profiles pp ON pp.id = h.profile_id
JOIN users pc ON pc.id = pp.admin_id
JOIN demo_reviews r ON r.email = pc.email AND h.completed_at::date = (now() - make_interval(days => r.days_ago))::date;

COMMIT;

SELECT u.business_name AS tienda,
       (SELECT COUNT(*) FROM products p WHERE p.id_users = u.id) AS nuevos,
       (SELECT COUNT(*) FROM secondhand_product s WHERE s.id_users = u.id) AS segunda_mano
FROM users u WHERE u.email LIKE '%@demo.local' AND u.store_enabled ORDER BY u.id;

SELECT pp.display_name AS profesional, pp.category AS categoria, pp.available AS disponible,
       (SELECT COUNT(*) FROM services_offered so WHERE so.user_id = pp.admin_id AND so.active) AS servicios,
       (SELECT ROUND(AVG(r.rating), 1) FROM service_hire_reviews r WHERE r.profile_id = pp.id) AS rating,
       (SELECT COUNT(*) FROM service_hire_reviews r WHERE r.profile_id = pp.id) AS resenas
FROM professional_profiles pp JOIN users u ON u.id = pp.admin_id
WHERE u.email LIKE '%@demo.local' ORDER BY pp.id;
