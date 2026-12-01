-- ========================================================
-- V16: segunda mano en la busqueda de ventas y en el historial del cliente
-- ========================================================
-- V13 metio sh_sales en dashboard, rankings, reportes y clients_summary, pero dejo fuera
-- view_of_sales (/api/sales-items/*) y view_of_client_history (/client/user-payments).
-- Ahora las dos unen ventas normales + segunda mano (UNION ALL).
--
-- Los ids de items salen de tablas distintas (sale_items / sh_sales_item) y pueden repetirse:
-- la columna nueva sale_type ('NEW' | 'SECOND_HAND') los distingue. La pareja
-- (sale_type, id) es unica. Va al FINAL para no mover las columnas que ya leen las proyecciones.
-- En el historial, sale_id + sale_type dicen a que endpoint de cancelacion ir
-- (/api/sale/{id}/cancel o /api/sh-sale/{id}/cancel).
-- ========================================================

DROP VIEW IF EXISTS view_of_sales;
DROP VIEW IF EXISTS view_of_client_history;

-- --------------------------------------------------------
-- Busqueda de ventas del admin: todos los items (el estado dice si se cancelo).
-- --------------------------------------------------------
CREATE VIEW view_of_sales AS
SELECT si.id,
       s.user_id,
       c.full_name AS client_name,
       p.name      AS product_name,
       si.quantity,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS total_calculated,
       si.state::VARCHAR(20) AS state,
       COALESCE(si.date::date, s.created_at::date) AS date,
       'NEW'::VARCHAR(12) AS sale_type
FROM sale_items si
     LEFT JOIN sales s    ON s.id = si.sale_id
     LEFT JOIN clients c  ON c.id = COALESCE(si.client_id, s.client_id)
     LEFT JOIN products p ON p.id = si.product_id
UNION ALL
SELECT si.id,
       s.user_id,
       c.full_name AS client_name,
       sp.name     AS product_name,
       si.quantity,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS total_calculated,
       si.state::VARCHAR(20) AS state,
       COALESCE(si.date::date, s.created_at::date) AS date,
       'SECOND_HAND'::VARCHAR(12) AS sale_type
FROM sh_sales_item si
     LEFT JOIN sh_sales s            ON s.id = si.sh_sale_id
     LEFT JOIN clients c             ON c.id = COALESCE(si.client_id, s.client_id)
     LEFT JOIN secondhand_product sp ON sp.id = si.sh_product_id;

-- --------------------------------------------------------
-- Historial del cliente: mismas columnas que V11 + sale_type.
-- total_amount = cobrado neto de reembolsos de la venta; item_discount = descuento del item.
-- --------------------------------------------------------
CREATE VIEW view_of_client_history AS
SELECT si.id                     AS sale_item_id,
       s.client_id,
       c.full_name               AS client_name,
       c.email                   AS client_email,
       c.address                 AS client_address,
       s.id                      AS sale_id,
       s.user_id,
       p.id                      AS product_id,
       p.name::VARCHAR(255)      AS product_name,
       p.category::VARCHAR(255)  AS product_category,
       si.quantity,
       si.unit_price::NUMERIC(12, 2)                               AS unit_price,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS subtotal,
       (s.total_amount - s.refunded_amount)::NUMERIC(12, 2)       AS total_amount,
       s.discount::NUMERIC(12, 2) AS discount,
       cp.cupon_code::VARCHAR(255) AS cupon_code,
       si.state::VARCHAR(20)     AS state,
       s.created_at              AS occurred_at,
       si.discount::NUMERIC(12, 2) AS item_discount,
       s.status::VARCHAR(20)     AS sale_status,
       'NEW'::VARCHAR(12)        AS sale_type
FROM sales s
     JOIN sale_items si ON si.sale_id = s.id
     JOIN clients c     ON c.id = s.client_id
     JOIN products p    ON p.id = si.product_id
     LEFT JOIN cupons cp ON cp.id = s.cupon_id
UNION ALL
SELECT si.id                     AS sale_item_id,
       s.client_id,
       c.full_name               AS client_name,
       c.email                   AS client_email,
       c.address                 AS client_address,
       s.id                      AS sale_id,
       s.user_id,
       sp.id                     AS product_id,
       sp.name::VARCHAR(255)     AS product_name,
       sp.category::VARCHAR(255) AS product_category,
       si.quantity,
       si.unit_price::NUMERIC(12, 2)                               AS unit_price,
       (COALESCE(si.quantity, 0) * si.unit_price)::NUMERIC(12, 2) AS subtotal,
       (s.total_amount - s.refunded_amount)::NUMERIC(12, 2)       AS total_amount,
       s.discount::NUMERIC(12, 2) AS discount,
       cp.sh_cupon_code::VARCHAR(255) AS cupon_code,
       si.state::VARCHAR(20)     AS state,
       s.created_at              AS occurred_at,
       si.discount::NUMERIC(12, 2) AS item_discount,
       s.status::VARCHAR(20)     AS sale_status,
       'SECOND_HAND'::VARCHAR(12) AS sale_type
FROM sh_sales s
     JOIN sh_sales_item si           ON si.sh_sale_id = s.id
     JOIN clients c                  ON c.id = s.client_id
     JOIN secondhand_product sp      ON sp.id = si.sh_product_id
     LEFT JOIN secondhand_cupons cp  ON cp.id = s.cupon_id;
