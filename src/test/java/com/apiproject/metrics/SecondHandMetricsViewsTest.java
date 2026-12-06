package com.apiproject.metrics;

import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.repositories.admin.DashboardRepository;
import com.apiproject.repositories.admin.RankingsRepository;
import com.apiproject.repositories.projection.DashboardProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V13: una venta de segunda mano tiene que contar en dashboard, resumen de clientes,
 * reportes y rankings. Corre contra el Postgres real; @Transactional revierte todo al final.
 */
@SpringBootTest
@Transactional
class SecondHandMetricsViewsTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private RankingsRepository rankingsRepository;
    @Autowired private DashboardRepository dashboardRepository;

    private long adminId;
    private long clientId;
    private long shProductId;

    @BeforeEach
    void seed() {
        adminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES ('v13-admin@test.local', 'x') RETURNING id", Long.class);
        clientId = jdbc.queryForObject(
                "INSERT INTO clients (full_name, email) VALUES ('Cliente V13', 'v13-client@test.local') RETURNING id", Long.class);
        shProductId = jdbc.queryForObject("""
                INSERT INTO secondhand_product (name, price, stock, category, active, time_of_use,
                                                level_of_secondhand_product, id_users)
                VALUES ('Bici usada', 100.00, 5, 'Deporte', true, now(), 2, ?) RETURNING id
                """, Long.class, adminId);

        // Venta SH: 2 x 100 con 20 de descuento -> 180 cobrado
        long shSaleId = jdbc.queryForObject("""
                INSERT INTO sh_sales (client_id, user_id, total_amount, discount, created_at)
                VALUES (?, ?, 180.00, 20.00, now()) RETURNING id
                """, Long.class, clientId, adminId);
        jdbc.update("""
                INSERT INTO sh_sales_item (sh_sale_id, sh_product_id, quantity, client_id, state, date, unit_price, discount)
                VALUES (?, ?, 2, ?, 'COMPLETED', now(), 100.00, 20.00)
                """, shSaleId, shProductId, clientId);
    }

    @Test
    void dashboard_sumaLaVentaSH_yCuentaElCatalogoSH() {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT monthly_total, number_of_products, count_clients FROM view_of_dashboard WHERE user_id = ?", adminId);
        assertEquals(0, new BigDecimal("180.00").compareTo((BigDecimal) row.get("monthly_total")));
        assertEquals(1L, ((Number) row.get("number_of_products")).longValue());
        assertEquals(1L, ((Number) row.get("count_clients")).longValue());
    }

    @Test
    void resumenDeClientes_incluyeLoGastadoEnSH() {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT total_quantity, total_spent, total_discount, total_spent_discount FROM clients_summary WHERE id = ? AND user_id = ?",
                clientId, adminId);
        assertEquals(2L, ((Number) row.get("total_quantity")).longValue());
        assertEquals(0, new BigDecimal("200.00").compareTo((BigDecimal) row.get("total_spent")));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) row.get("total_discount")));
        assertEquals(0, new BigDecimal("180.00").compareTo((BigDecimal) row.get("total_spent_discount")));
    }

    @Test
    void reportes_traenLaFilaSH_conSuTipo() {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT product_name, total_calculated, sale_type FROM report_view_dashboard WHERE user_id = ?", adminId);
        assertEquals("Bici usada", row.get("product_name"));
        assertEquals(0, new BigDecimal("200.00").compareTo((BigDecimal) row.get("total_calculated")));
        assertEquals("SECOND_HAND", row.get("sale_type"));
    }

    @Test
    void rankings_incluyenClienteYProductoSH() {
        jdbc.execute("REFRESH MATERIALIZED VIEW three_best_clients");
        jdbc.execute("REFRESH MATERIALIZED VIEW three_best_products");

        assertEquals(1L, jdbc.queryForObject(
                "SELECT amount_of_buys FROM three_best_clients WHERE user_id = ? AND client_id = ?",
                Long.class, adminId, clientId));
        Map<String, Object> product = jdbc.queryForMap(
                "SELECT product_id, product_type FROM three_best_products WHERE users_id = ?", adminId);
        assertEquals(shProductId, ((Number) product.get("product_id")).longValue());
        assertEquals("SECOND_HAND", product.get("product_type"));

        // el record mapea la columna nueva al final
        List<TheThreeBestProducts> top = rankingsRepository.findAllByUserId(adminId);
        assertEquals(1, top.size());
        assertEquals("SECOND_HAND", top.getFirst().productType());
        assertEquals(1L, top.getFirst().amountOfBuys());
    }

    @Test
    void dashboardRepository_totalesNoSeInflanConVariosMeses() {
        // otra venta SH del mismo cliente en otro mes del anio actual (si estamos en enero, en el mismo mes)
        jdbc.update("""
                INSERT INTO sh_sales (client_id, user_id, total_amount, discount, created_at)
                VALUES (?, ?, 50.00, 0, CASE WHEN EXTRACT(MONTH FROM now()) = 1 THEN now()
                                             ELSE now() - INTERVAL '1 month' END)
                """, clientId, adminId);

        List<DashboardProjection> rows = dashboardRepository.findByUserIdBetween(adminId,
                LocalDate.now().withDayOfYear(1).atStartOfDay(),
                LocalDate.now().plusDays(1).atStartOfDay());
        DashboardProjection first = rows.getFirst();
        assertEquals(0, new BigDecimal("230.00").compareTo(first.getTotalSales()));
        assertEquals(1L, first.getTotalProducts());  // catalogo de 1 producto, no 1 x meses
        assertEquals(1L, first.getTotalClients());   // mismo cliente en 2 meses = 1
    }

    @Test
    void ventaSHCancelada_noCuentaEnDashboardNiResumen() {
        jdbc.update("UPDATE sh_sales SET status = 'CANCELLED', refunded_amount = total_amount WHERE user_id = ?", adminId);
        jdbc.update("UPDATE sh_sales_item SET state = 'CANCELLED' WHERE sh_product_id = ?", shProductId);

        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM view_of_dashboard WHERE user_id = ?", Integer.class, adminId));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM clients_summary WHERE user_id = ?", Integer.class, adminId));
    }
}
