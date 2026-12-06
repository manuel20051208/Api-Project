package com.apiproject.mcp;

import com.apiproject.DTOs.Admin.DashboardDTO;
import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.services.admin.DashboardService;
import com.apiproject.services.admin.RankingsService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import com.apiproject.security.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Tools del servidor MCP: lo que una IA puede hacer con la API. El starter de Spring AI encuentra
 * los metodos con {@link McpTool} y los publica en /mcp (nombre + descripcion + esquema JSON de los
 * parametros, sacado de la firma y de {@link McpToolParam}).
 *
 * <p>La IA elige la tool leyendo la descripcion: por eso dicen QUE devuelven y CUANDO usarlas.</p>
 *
 * <p>Todas son de solo lectura y actuan sobre el admin dueño de la API key (el mismo que tendria
 * la sesion en el front). Devuelven records propios y no los DTOs de la API: asi la respuesta va
 * corta y sin cosas que a la IA no le sirven (paginacion, ids internos).</p>
 */
@Component
public class SalesMcpTools {

    private final DashboardService dashboardService;
    private final RankingsService rankingsService;

    public SalesMcpTools(DashboardService dashboardService, RankingsService rankingsService) {
        this.dashboardService = dashboardService;
        this.rankingsService = rankingsService;
    }

    // ===== Respuestas (lo que ve la IA) =====

    public record SalesSummary(LocalDate from, LocalDate to, BigDecimal totalSales, Long productsSold,
                               Long clients, List<MonthSummary> months) { }

    public record MonthSummary(Integer year, String month, BigDecimal total, Long productsSold, Long clients) { }

    public record TopClient(int position, String name, Long purchases) { }

    public record TopProduct(int position, String name, String type, Long unitsSold) { }

    // ===== Tools =====

    @McpTool(name = "resumen_ventas",
            title = "Resumen de ventas",
            description = """
                    Total vendido, productos vendidos y clientes de la tienda en un rango de fechas,
                    con el desglose por mes. Usala para preguntas como 'cuanto vendi este mes' o
                    'como van las ventas este anio'. Sin fechas: desde el 1 de enero del anio en curso hasta hoy.""",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public SalesSummary salesSummary(
            @McpToolParam(required = false, description = "Fecha inicial inclusiva, yyyy-MM-dd") String from,
            @McpToolParam(required = false, description = "Fecha final inclusiva, yyyy-MM-dd") String to) {
        DashboardDTO d = dashboardService.getDashboard(requireAdmin(), parseDate("from", from), parseDate("to", to));
        List<MonthSummary> months = d.monthlyData().stream()
                .filter(m -> m.monthName() != null) // el DTO vacio trae un mes de relleno
                .map(m -> new MonthSummary(m.year(), m.monthName(), m.monthlyTotal(), m.numberOfProducts(), m.countClients()))
                .toList();
        return new SalesSummary(d.from(), d.to(), d.totalSales(), d.totalProducts(), d.totalClients(), months);
    }

    @McpTool(name = "mejores_clientes",
            title = "Mejores clientes",
            description = """
                    Top 3 de clientes que mas compras hicieron. Sin fechas: todo el historico.
                    Usala para 'quien es mi mejor cliente' o 'quienes compraron mas en marzo'.""",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public List<TopClient> bestClients(
            @McpToolParam(required = false, description = "Fecha inicial inclusiva, yyyy-MM-dd") String from,
            @McpToolParam(required = false, description = "Fecha final inclusiva, yyyy-MM-dd") String to) {
        List<TheThreeBestClients> rows = rankingsService.getBestClients(
                requireAdmin(), parseDate("from", from), parseDate("to", to));
        return IntStream.range(0, rows.size())
                .mapToObj(i -> new TopClient(i + 1, rows.get(i).name(), rows.get(i).amountOfBuys()))
                .toList();
    }

    @McpTool(name = "productos_mas_vendidos",
            title = "Productos mas vendidos",
            description = """
                    Top 3 de productos mas vendidos (nuevos y de segunda mano; type = NEW o SECOND_HAND).
                    Sin fechas: todo el historico. Usala para 'que es lo que mas se vende'.""",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public List<TopProduct> bestProducts(
            @McpToolParam(required = false, description = "Fecha inicial inclusiva, yyyy-MM-dd") String from,
            @McpToolParam(required = false, description = "Fecha final inclusiva, yyyy-MM-dd") String to) {
        List<TheThreeBestProducts> rows = rankingsService.getBestProducts(
                requireAdmin(), parseDate("from", from), parseDate("to", to));
        return IntStream.range(0, rows.size())
                .mapToObj(i -> new TopProduct(i + 1, rows.get(i).name(), rows.get(i).productType(), rows.get(i).amountOfBuys()))
                .toList();
    }

    // ===== Apoyo =====

    /**
     * Admin dueño de la API key con la que llego la peticion (lo pone McpApiKeyAuthenticationFilter).
     * En un entorno servlet Spring AI ejecuta la tool en el mismo hilo de la peticion, por eso el
     * SecurityContext esta disponible aqui.
     */
    private Long requireAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user && user.id() != null) {
            return user.id();
        }
        // El mensaje le llega a la IA como error de la tool: que sepa por que fallo.
        throw new IllegalStateException("No se pudo identificar la tienda de esta API key");
    }

    /** Las fechas llegan como texto (mas facil para la IA que un tipo fecha); vacio = sin filtro. */
    private static LocalDate parseDate(String field, String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " debe tener formato yyyy-MM-dd, llego: " + value);
        }
    }
}
