-- ========================================================
-- V13: ventas de segunda mano (sh_sales / sh_sales_item) dentro de las metricas
-- ========================================================
-- Antes: dashboard, rankings, reportes Excel/PDF y resumen de clientes leian solo
-- sales / sale_items, asi que comprar un producto de segunda mano no sumaba en nada.
-- Ahora cada vista une las dos fuentes (UNION ALL) con las mismas reglas de V11:
-- precio historico (unit_price), descuento por item y sin lo cancelado.
--
-- Columnas nuevas (al FINAL, para no mover las que ya leen proyecciones y records):
--   * three_best_products.product_type   'NEW' | 'SECOND_HAND' (los ids salen de tablas distintas)
--   * report_view_dashboard.sale_type    'NEW' | 'SECOND_HAND'
--
-- Sin tocar: view_of_sales (busqueda de ventas) y view_of_client_history; la segunda
-- mano tiene sus propios historiales en /api/sh-sale/client|admin.
-- ========================================================

DROP MATERIALIZED VIEW IF EXISTS three_best_clients;
DROP MATERIALIZED VIEW IF EXISTS three_best_products;
DROP VIEW IF EXISTS report_view_dashboard;
DROP VIEW IF EXISTS clients_summary;
DROP VIEW IF EXISTS view_of_dashboard;

-- --------------------------------------------------------
-- Dashboard mensual: neto de reembolsos, sin ventas canceladas por completo.
-- number_of_products = catalogo ACTIVO del admin (nuevos + segunda mano); es el mismo
-- valor en todos los meses (el total se toma con MAX en DashboardRepository).
-- --------------------------------------------------------
CREATE VIEW view_of_dashboard AS
WITH all_sales AS (
    SELECT user_id, client_id, created_at, total_amount - refunded_amount AS net_amount
    FROM sales
    WHERE status <> 'CANCELLED'
    UNION ALL
    SELECT user_id, client_id, created_at, total_amount - refunded_amount AS net_amount
    FROM sh_sales
    WHERE status <> 'CANCELLED'
)
SELECT ((a.user_id * 1000000)::NUMERIC + EXTRACT(YEAR FROM a.created_at) * 100 + EXTRACT(MONTH FROM a.created_at))::BIGINT AS id,
       a.user_id,
       EXTRACT(MONTH FROM a.created_at)::INTEGER AS month_number,
       EXTRACT(YEAR FROM a.created_at)::INTEGER  AS sales_year,
       INITCAP(TRIM(BOTH FROM TO_CHAR(MIN(a.created_at), 'TMMonth'))) AS month_name,
       SUM(a.net_amount)::NUMERIC(14, 2) AS monthly_total,
       ((SELECT COUNT(*) FROM products p WHERE p.id_users = a.user_id AND p.active)
        + (SELECT COUNT(*) FROM secondhand_product sp WHERE sp.id_users = a.user_id AND sp.active)) AS number_of_products,
       COUNT(DISTINCT a.client_id) AS count_clients
FROM all_sales a
WHERE a.user_id IS NOT NULL
  AND EXTRACT(YEAR FROM a.created_at) = EXTRACT(YEAR FROM CURRENT_DATE)
GROUP BY a.user_id, EXTRACT(YEAR FROM a.created_at), EXTRACT(MONTH FROM a.created_at)
ORDER BY a.user_id, EXTRACT(YEAR FROM a.created_at)::INTEGER, EXTRACT(MONTH FROM a.created_at)::INTEGER;

-- --------------------------------------------------------
-- Reportes Excel/PDF: todos los items (el estado dice si se cancelo) + tipo de venta.
-- --------------------------------------------------------
CREATE VIEW report_view_dashboard AS
SELECT s.user_id,
       c.full_name AS client_name,
       p.name      AS product_name,
       si.quantity,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS total_calculated,
       si.state,
       COALESCE(si.date, s.created_at) AS date,
       p.price AS current_amount,
       'NEW'::VARCHAR(12) AS sale_type
FROM sale_items si
     LEFT JOIN sales s    ON s.id = si.sale_id
     LEFT JOIN clients c  ON c.id = COALESCE(si.client_id, s.client_id)
     LEFT JOIN products p ON p.id = si.product_id
UNION ALL
SELECT s.user_id,
       c.full_name AS client_name,
       sp.name     AS product_name,
       si.quantity,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS total_calculated,
       si.state,
       COALESCE(si.date, s.created_at) AS date,
       sp.price AS current_amount,
       'SECOND_HAND'::VARCHAR(12) AS sale_type
FROM sh_sales_item si
     LEFT JOIN sh_sales s            ON s.id = si.sh_sale_id
     LEFT JOIN clients c             ON c.id = COALESCE(si.client_id, s.client_id)
     LEFT JOIN secondhand_product sp ON sp.id = si.sh_product_id;

-- --------------------------------------------------------
-- Resumen por cliente: items NO cancelados de las dos fuentes.
-- --------------------------------------------------------
CREATE VIEW clients_summary (id, user_id, full_name, email, total_quantity, total_spent, total_discount,
                             total_spent_discount, latest_sale) AS
WITH all_items AS (
    SELECT COALESCE(si.client_id, s.client_id) AS client_id, s.user_id, si.quantity, si.unit_price, si.discount,
           COALESCE(si.date, s.created_at) AS sold_at
    FROM sale_items si
         JOIN sales s ON s.id = si.sale_id
    WHERE si.state IS DISTINCT FROM 'CANCELLED'
    UNION ALL
    SELECT COALESCE(si.client_id, s.client_id) AS client_id, s.user_id, si.quantity, si.unit_price, si.discount,
           COALESCE(si.date, s.created_at) AS sold_at
    FROM sh_sales_item si
         JOIN sh_sales s ON s.id = si.sh_sale_id
    WHERE si.state IS DISTINCT FROM 'CANCELLED'
)
SELECT c.id,
       x.user_id,
       c.full_name,
       c.email,
       COALESCE(SUM(x.quantity), 0)::NUMERIC(38, 0)                                 AS total_quantity,
       COALESCE(SUM(x.quantity * x.unit_price), 0)::NUMERIC(38, 2)                 AS total_spent,
       COALESCE(SUM(x.discount), 0)::NUMERIC(38, 2)                                 AS total_discount,
       COALESCE(SUM(x.quantity * x.unit_price) - SUM(x.discount), 0)::NUMERIC(38, 2) AS total_spent_discount,
       MAX(x.sold_at)                                                               AS latest_sale
FROM clients c
     LEFT JOIN all_items x ON x.client_id = c.id
GROUP BY c.id, x.user_id, c.full_name, c.email;

-- --------------------------------------------------------
-- Rankings (materializadas; las refresca MaterializedViewRefreshService cada 5 min).
-- --------------------------------------------------------
CREATE MATERIALIZED VIEW three_best_clients AS
SELECT c.id AS client_id,
       x.user_id,
       c.full_name AS name,
       COUNT(*) AS amount_of_buys
FROM (
    SELECT client_id, user_id FROM sales    WHERE status <> 'CANCELLED'
    UNION ALL
    SELECT client_id, user_id FROM sh_sales WHERE status <> 'CANCELLED'
) x
     JOIN clients c ON c.id = x.client_id
GROUP BY c.id, x.user_id, c.full_name;
CREATE UNIQUE INDEX uq_three_best_clients ON three_best_clients (user_id, client_id);

CREATE MATERIALIZED VIEW three_best_products AS
SELECT p.id AS product_id,
       s.user_id AS users_id,
       p.name,
       COUNT(*) AS amount_of_buys,
       'NEW'::VARCHAR(12) AS product_type
FROM sale_items si
     JOIN sales s    ON s.id = si.sale_id
     JOIN products p ON p.id = si.product_id
WHERE si.state IS DISTINCT FROM 'CANCELLED'
GROUP BY p.id, s.user_id, p.name
UNION ALL
SELECT sp.id AS product_id,
       s.user_id AS users_id,
       sp.name,
       COUNT(*) AS amount_of_buys,
       'SECOND_HAND'::VARCHAR(12) AS product_type
FROM sh_sales_item si
     JOIN sh_sales s            ON s.id = si.sh_sale_id
     JOIN secondhand_product sp ON sp.id = si.sh_product_id
WHERE si.state IS DISTINCT FROM 'CANCELLED'
GROUP BY sp.id, s.user_id, sp.name;
CREATE UNIQUE INDEX uq_three_best_products ON three_best_products (users_id, product_type, product_id);
