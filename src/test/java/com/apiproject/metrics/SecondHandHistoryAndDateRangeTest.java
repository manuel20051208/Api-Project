package com.apiproject.metrics;

import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.repositories.admin.DashboardRepository;
import com.apiproject.repositories.admin.RankingsRepository;
import com.apiproject.repositories.admin.ReportDashboardRepository;
import com.apiproject.repositories.admin.SaleItemViewRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.projection.ClientHistoryProjection;
import com.apiproject.repositories.projection.DashboardProjection;
import com.apiproject.repositories.projection.SaleItemViewProjection;
import com.apiproject.services.admin.MetricsDateRange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V16 (segunda mano en view_of_sales y view_of_client_history) + rango de fechas en
 * dashboard, rankings y reportes. Corre contra el Postgres real; @Transactional revierte todo.
 *
 * Datos: el mismo cliente compra
 *   - hoy: 1 producto NUEVO (1 x 50) y 1 de SEGUNDA MANO con cupon SH (2 x 100 - 20 = 180)
 *   - hace 400 dias: 1 producto NUEVO (1 x 70), fuera del rango del anio en curso
 */
@SpringBootTest
@Transactional
class SecondHandHistoryAndDateRangeTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private SaleItemViewRepository saleItemViewRepository;
    @Autowired private ClientRepository clientRepository;
    @Autowired private DashboardRepository dashboardRepository;
    @Autowired private RankingsRepository rankingsRepository;
    @Autowired private ReportDashboardRepository reportDashboardRepository;

    private long adminId;
    private long clientId;
    private long productId;
    private long shProductId;

    @BeforeEach
    void seed() {
        adminId = jdbc.queryForObject(
                "INSERT INTO users (email, password) VALUES ('v16-admin@test.local', 'x') RETURNING id", Long.class);
        clientId = jdbc.queryForObject(
                "INSERT INTO clients (full_name, email) VALUES ('Cliente V16', 'v16-client@test.local') RETURNING id", Long.class);
        productId = jdbc.queryForObject("""
                INSERT INTO products (name, price, stock, category, active, id_users)
                VALUES ('Lampara nueva', 50.00, 10, 'Hogar', true, ?) RETURNING id
                """, Long.class, adminId);
        shProductId = jdbc.queryForObject("""
                INSERT INTO secondhand_product (name, price, stock, category, active, time_of_use,
                                                level_of_secondhand_product, id_users)
                VALUES ('Bici usada V16', 100.00, 5, 'Deporte', true, now(), 2, ?) RETURNING id
                """, Long.class, adminId);
        long shCuponId = jdbc.queryForObject("""
                INSERT INTO secondhand_cupons (sh_cupon_code, cupon_date_limit, discount, quantity, user_id)
                VALUES ('V16SH', now() + INTERVAL '10 days', 10, 5, ?) RETURNING id
                """, Long.class, adminId);

        newSale(50.00, 1, "now()");
        newSale(70.00, 1, "now() - INTERVAL '400 days'");

        long shSaleId = jdbc.queryForObject("""
                INSERT INTO sh_sales (client_id, user_id, total_amount, discount, cupon_id, created_at)
                VALUES (?, ?, 180.00, 20.00, ?, now()) RETURNING id
                """, Long.class, clientId, adminId, shCuponId);
        jdbc.update("""
                INSERT INTO sh_sales_item (sh_sale_id, sh_product_id, quantity, client_id, state, date, unit_price, discount)
                VALUES (?, ?, 2, ?, 'COMPLETED', now(), 100.00, 20.00)
                """, shSaleId, shProductId, clientId);
    }

    private void newSale(double unitPrice, int qty, String createdAtSql) {
        long saleId = jdbc.queryForObject(
                "INSERT INTO sales (client_id, user_id, total_amount, created_at) VALUES (?, ?, ?, " + createdAtSql + ") RETURNING id",
                Long.class, clientId, adminId, unitPrice * qty);
        jdbc.update("INSERT INTO sale_items (sale_id, product_id, quantity, client_id, state, date, unit_price) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', " + createdAtSql + ", ?)",
                saleId, productId, qty, clientId, unitPrice);
    }

    // ---------------- V16: vistas ----------------

    @Test
    void busquedaDeVentas_incluyeSegundaMano_conSuTipo() {
        Page<SaleItemViewProjection> page = saleItemViewRepository.findAll(adminId,
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "date").and(Sort.by("sale_type"))));
        assertEquals(3, page.getTotalElements());

        SaleItemViewProjection sh = page.getContent().stream()
                .filter(r -> "SECOND_HAND".equals(r.getSaleType())).findFirst().orElseThrow();
        assertEquals("Bici usada V16", sh.getProductName());
        assertEquals(0, new BigDecimal("200.00").compareTo(sh.getTotalCalculated()));

        assertEquals(1, saleItemViewRepository.findALlByProductName(adminId, "Bici usada V16").size());
        assertEquals(3, saleItemViewRepository.findAllByClientName(adminId, "Cliente V16").size());
    }

    @Test
    void historialDelCliente_incluyeSegundaMano_conCuponYTipo() {
        List<ClientHistoryProjection> history = clientRepository.showClientBuy(clientId);
        assertEquals(3, history.size());

        ClientHistoryProjection sh = history.stream()
                .filter(h -> "SECOND_HAND".equals(h.getSaleType())).findFirst().orElseThrow();
        assertEquals(shProductId, sh.getProductId());
        assertEquals("Deporte", sh.getProductCategory());
        assertEquals("V16SH", sh.getCuponCode());
        assertEquals(0, new BigDecimal("200.00").compareTo(sh.getSubtotal()));
        assertEquals(0, new BigDecimal("180.00").compareTo(sh.getTotalAmount()));
        assertEquals(0, new BigDecimal("20.00").compareTo(sh.getItemDiscount()));
        assertEquals("COMPLETED", sh.getSaleStatus());

        assertEquals(2, history.stream().filter(h -> "NEW".equals(h.getSaleType())).count());

        Page<ClientHistoryProjection> paged = clientRepository.showClientBuyPaginated(clientId,
                PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "occurred_at")));
        assertEquals(3, paged.getTotalElements());
    }

    // ---------------- Rango de fechas ----------------

    @Test
    void dashboard_porDefectoSoloElAnioEnCurso_yConRangoAmplioIncluyeLoViejo() {
        MetricsDateRange year = MetricsDateRange.forDashboard(null, null);
        List<DashboardProjection> rows = dashboardRepository.findByUserIdBetween(
                adminId, year.fromInclusive(), year.toExclusive());
        assertEquals(1, rows.size());                               // solo el mes actual
        assertEquals(0, new BigDecimal("230.00").compareTo(rows.getFirst().getTotalSales())); // 50 + 180
        assertEquals(2L, rows.getFirst().getTotalProducts());       // catalogo: 1 nuevo + 1 SH
        assertEquals(1L, rows.getFirst().getTotalClients());

        MetricsDateRange wide = MetricsDateRange.forDashboard(LocalDate.now().minusDays(500), null);
        List<DashboardProjection> all = dashboardRepository.findByUserIdBetween(
                adminId, wide.fromInclusive(), wide.toExclusive());
        assertEquals(2, all.size());                                // mes viejo + mes actual, en orden
        assertTrue(all.get(0).getSalesYear() * 100 + all.get(0).getMonthNumber()
                < all.get(1).getSalesYear() * 100 + all.get(1).getMonthNumber());
        assertEquals(0, new BigDecimal("300.00").compareTo(all.getFirst().getTotalSales()));
        assertEquals(1L, all.getFirst().getTotalClients());        // mismo cliente en 2 meses = 1
    }

    @Test
    void dashboard_elUltimoDiaDelRangoEsInclusivo() {
        MetricsDateRange today = MetricsDateRange.forDashboard(LocalDate.now(), LocalDate.now());
        List<DashboardProjection> rows = dashboardRepository.findByUserIdBetween(
                adminId, today.fromInclusive(), today.toExclusive());
        assertEquals(0, new BigDecimal("230.00").compareTo(rows.getFirst().getTotalSales()));
    }

    @Test
    void rankings_conRango_ignoranLoDeFuera() {
        MetricsDateRange old = MetricsDateRange.openStart(null, LocalDate.now().minusDays(300));
        List<TheThreeBestProducts> oldTop = rankingsRepository.findBestProductsBetween(
                adminId, old.fromInclusive(), old.toExclusive());
        assertEquals(1, oldTop.size());
        assertEquals(productId, oldTop.getFirst().productId());
        assertEquals("NEW", oldTop.getFirst().productType());

        MetricsDateRange recent = MetricsDateRange.openStart(LocalDate.now().minusDays(30), null);
        List<TheThreeBestProducts> recentTop = rankingsRepository.findBestProductsBetween(
                adminId, recent.fromInclusive(), recent.toExclusive());
        assertEquals(2, recentTop.size());
        assertTrue(recentTop.stream().anyMatch(p -> "SECOND_HAND".equals(p.productType())
                && p.productId() == shProductId));

        List<TheThreeBestClients> clients = rankingsRepository.findBestClientsBetween(
                adminId, recent.fromInclusive(), recent.toExclusive());
        assertEquals(1, clients.size());
        assertEquals(2L, clients.getFirst().amountOfBuys());       // 1 normal + 1 SH en el rango
        assertEquals(adminId, clients.getFirst().userId());
    }

    @Test
    void reportes_conRango_filtranPorFecha() {
        assertEquals(3, reportDashboardRepository.findAllDashboard(adminId).size());

        MetricsDateRange recent = MetricsDateRange.openStart(LocalDate.now().minusDays(30), null);
        assertEquals(2, reportDashboardRepository.findAllDashboardBetween(
                adminId, recent.fromInclusive(), recent.toExclusive()).size());
    }

    @Test
    void rango_fromPosteriorATo_es400() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> MetricsDateRange.forDashboard(LocalDate.of(2026, 5, 2), LocalDate.of(2026, 5, 1)));
        assertEquals(400, ex.getStatusCode().value());
    }
}
