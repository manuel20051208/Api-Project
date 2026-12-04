package com.apiproject.services.search;

import com.apiproject.services.professional.TrustMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NearbyProfessionalRankingTest {
    @Test
    void confianzaDistanciaCoberturaYDisponibilidadAjustanElOrden() {
        assertEquals(4.0, TrustMath.bayesianRating(null, 0));
        assertTrue(TrustMath.bayesianRating(5.0, 1) < TrustMath.bayesianRating(4.8, 40));
        double near = NearbyProfessionalSearchService.rankScore(1, 1, 10, 4.8, 40, true, true);
        assertTrue(near > NearbyProfessionalSearchService.rankScore(1, 5, 10, 4.8, 40, true, true));
        assertEquals(near * 0.85 * 0.9,
                NearbyProfessionalSearchService.rankScore(1, 1, 10, 4.8, 40, false, false), 1e-10);
    }
}
