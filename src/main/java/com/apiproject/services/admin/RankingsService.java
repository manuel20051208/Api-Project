package com.apiproject.services.admin;

import com.apiproject.DTOs.General.TheThreeBestClients;
import com.apiproject.DTOs.General.TheThreeBestProducts;
import com.apiproject.config.CacheConstants;
import com.apiproject.repositories.admin.RankingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

// Top 3 de clientes y productos del admin para el dashboard
@Service
@RequiredArgsConstructor
public class RankingsService {

    private final RankingsRepository rankingsRepository;

    /**
     * Top 3 clientes. Sin from/to: historico completo desde la vista materializada (rapido,
     * refrescada cada 5 min). Con alguno: consulta en vivo sobre el rango (inclusivo por dia).
     */
    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.BEST_CLIENTS, key = "#userId + '-' + #from + '-' + #to")
    public List<TheThreeBestClients> getBestClients(Long userId, LocalDate from, LocalDate to) {
        if (MetricsDateRange.isEmpty(from, to)) {
            return rankingsRepository.findAllByUser(userId);
        }
        MetricsDateRange range = MetricsDateRange.openStart(from, to);
        return rankingsRepository.findBestClientsBetween(userId, range.fromInclusive(), range.toExclusive());
    }

    /** Top 3 productos (normales y de segunda mano). Mismas reglas de rango que getBestClients. */
    @Transactional(readOnly = true)
    @Cacheable(value = CacheConstants.BEST_PRODUCTS, key = "#userId + '-' + #from + '-' + #to")
    public List<TheThreeBestProducts> getBestProducts(Long userId, LocalDate from, LocalDate to) {
        if (MetricsDateRange.isEmpty(from, to)) {
            return rankingsRepository.findAllByUserId(userId);
        }
        MetricsDateRange range = MetricsDateRange.openStart(from, to);
        return rankingsRepository.findBestProductsBetween(userId, range.fromInclusive(), range.toExclusive());
    }
}
