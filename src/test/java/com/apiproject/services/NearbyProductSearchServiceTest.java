package com.apiproject.services;

import com.apiproject.DTOs.Search.NearbyProductStoreDTO;
import com.apiproject.DTOs.Search.ProductSearchHitDTO;
import com.apiproject.repositories.general.StoreLocatorRepository;
import com.apiproject.repositories.projection.NearbyStoreProjection;
import com.apiproject.repositories.projection.StorePhoneProjection;
import com.apiproject.services.general.StoreLocatorService;
import com.apiproject.services.search.NearbyProductSearchService;
import com.apiproject.services.search.ProductSearchEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NearbyProductSearchServiceTest {

    @Mock private StoreLocatorService storeLocatorService;
    @Mock private ProductSearchEngine productSearchEngine;
    @Mock private StoreLocatorRepository storeLocatorRepository;
    @InjectMocks private NearbyProductSearchService service;

    @Test
    void validaConsultaYLimitesAntesDeBuscar() {
        for (String q : new String[]{null, "", " ", " a ", "x".repeat(201)}) {
            assertBadRequest(() -> service.search(q, 4.0, -74.0, null, null, null));
        }
        for (int limit : new int[]{0, 26}) {
            assertBadRequest(() -> service.search("pan", 4.0, -74.0, null, limit, null));
        }
        for (int perStore : new int[]{0, 11}) {
            assertBadRequest(() -> service.search("pan", 4.0, -74.0, null, null, perStore));
        }
        assertBadRequest(() -> service.search("pan", null, -74.0, null, null, null));
        verifyNoInteractions(storeLocatorService, productSearchEngine, storeLocatorRepository);
    }

    @Test
    void sinTiendasDevuelveVacioSinLlamarAlMotor() {
        when(storeLocatorService.findNearbyProjections(4.0, -74.0, null, 50)).thenReturn(List.of());
        assertTrue(service.search(" pan ", 4.0, -74.0, null, null, null).isEmpty());
        verifyNoInteractions(productSearchEngine, storeLocatorRepository);
    }

    @Test
    void agrupaRespetaOrdenYTopeDescartaTiendasSinHitsEIncluyeTelefono() {
        List<NearbyStoreProjection> stores = List.of(store(1, 1), store(2, 2), store(3, 3));
        when(storeLocatorService.findNearbyProjections(4.0, -74.0, null, 50))
                .thenReturn(stores);
        ProductSearchHitDTO a = hit(1, 10, 0.9);
        ProductSearchHitDTO b = hit(2, 20, 0.8);
        ProductSearchHitDTO c = hit(1, 11, 0.7);
        ProductSearchHitDTO d = hit(1, 12, 0.6);
        when(productSearchEngine.search("pan", List.of(1L, 2L, 3L), 24))
                .thenReturn(List.of(a, b, c, d));
        List<StorePhoneProjection> phones = List.of(phone(1, 3001234567L), phone(2, null));
        when(storeLocatorRepository.findPhonesByAdminIds(anyCollection())).thenReturn(phones);

        List<NearbyProductStoreDTO> result = service.search(" pan ", 4.0, -74.0, null, null, 2);

        assertEquals(List.of(1L, 2L), result.stream().map(NearbyProductStoreDTO::adminId).toList());
        assertEquals(List.of(a, c), result.getFirst().matchedProducts());
        assertEquals(3, result.getFirst().totalMatches());
        assertEquals(List.of("Comida"), result.getFirst().matchedCategories());
        assertEquals(0.97, result.getFirst().relevance());
        assertEquals("3001234567", result.getFirst().phone());
        assertNull(result.get(1).phone());
        assertEquals(new BigDecimal("1.00"), result.getFirst().distanceKm());
        verify(storeLocatorRepository).findPhonesByAdminIds(argThat(ids -> ids.size() == 2 && ids.containsAll(List.of(1L, 2L))));
    }

    @Test
    void rankingCombinaRelevanciaYProximidadConDesempatePorDistancia() {
        List<NearbyStoreProjection> stores = List.of(store(1, 9), store(2, 1), store(3, 2));
        when(storeLocatorService.findNearbyProjections(4.0, -74.0, 10.0, 50))
                .thenReturn(stores);
        when(productSearchEngine.search("pan", List.of(1L, 2L, 3L), 36))
                .thenReturn(List.of(hit(1, 10, 0.9), hit(2, 20, 0.7), hit(3, 30, 0.0)));
        when(storeLocatorRepository.findPhonesByAdminIds(anyCollection())).thenReturn(List.of());

        List<NearbyProductStoreDTO> result = service.search("pan", 4.0, -74.0, 10.0, 2, null);

        // 0.7 / 1.1 = 0.6364; 0.9 / 1.9 = 0.4737.
        assertEquals(List.of(2L, 1L), result.stream().map(NearbyProductStoreDTO::adminId).toList());
        assertEquals(0.6364, result.getFirst().rankScore());
        assertEquals(0.4737, result.get(1).rankScore());
    }

    private static void assertBadRequest(Executable action) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST.value(), ex.getStatusCode().value());
    }

    private static NearbyStoreProjection store(long id, double distance) {
        NearbyStoreProjection store = mock(NearbyStoreProjection.class);
        lenient().when(store.getAdminId()).thenReturn(id);
        lenient().when(store.getBusinessName()).thenReturn("Tienda " + id);
        lenient().when(store.getLatitude()).thenReturn(new BigDecimal("4.000000"));
        lenient().when(store.getLongitude()).thenReturn(new BigDecimal("-74.000000"));
        lenient().when(store.getDistanceKm()).thenReturn(distance);
        return store;
    }

    private static StorePhoneProjection phone(long id, Long number) {
        StorePhoneProjection phone = mock(StorePhoneProjection.class);
        lenient().when(phone.getAdminId()).thenReturn(id);
        lenient().when(phone.getPhone()).thenReturn(number);
        return phone;
    }

    private static ProductSearchHitDTO hit(long adminId, long productId, double score) {
        return new ProductSearchHitDTO(ProductSearchHitDTO.NEW, productId, "Pan", "Comida", "",
                BigDecimal.ONE, 1, null, adminId, "Tienda " + adminId, score, "TEXT");
    }
}
