package com.apiproject.services;

import com.apiproject.entities.general.Product;
import com.apiproject.exceptions.ResourceNotFoundException;
import com.apiproject.repositories.general.ProductFavoriteRepository;
import com.apiproject.repositories.general.ProductRepository;
import com.apiproject.services.general.ProductFavoriteService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** /api/favorites: alta idempotente, solo productos activos, paginacion acotada. */
@ExtendWith(MockitoExtension.class)
class ProductFavoriteServiceTest {

    private static final long CLIENT_ID = 3L;

    @Mock private ProductFavoriteRepository productFavoriteRepository;
    @Mock private ProductRepository productRepository;
    @InjectMocks private ProductFavoriteService service;

    private static Product product(long id, boolean active) {
        Product p = new Product();
        p.setId(id);
        p.setActive(active);
        return p;
    }

    @Test
    void add_productoActivo_creaYLaSegundaVezNoDuplica() {
        when(productRepository.findById(10L)).thenReturn(Optional.of(product(10L, true)));
        when(productFavoriteRepository.insertIfAbsent(CLIENT_ID, 10L)).thenReturn(1, 0);

        assertTrue(service.add(CLIENT_ID, 10L));
        assertFalse(service.add(CLIENT_ID, 10L));
    }

    @Test
    void add_productoInexistenteOInactivo_404SinInsertar() {
        when(productRepository.findById(10L)).thenReturn(Optional.empty());
        when(productRepository.findById(11L)).thenReturn(Optional.of(product(11L, false)));

        assertThrows(ResourceNotFoundException.class, () -> service.add(CLIENT_ID, 10L));
        assertThrows(ResourceNotFoundException.class, () -> service.add(CLIENT_ID, 11L));
        verify(productFavoriteRepository, never()).insertIfAbsent(anyLong(), anyLong());
    }

    @Test
    void findMine_sizeFueraDeRango_400() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.findMine(CLIENT_ID, 0, 51));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertThrows(ResponseStatusException.class, () -> service.findMine(CLIENT_ID, -1, 10));
        verifyNoInteractions(productFavoriteRepository);
    }

    @Test
    void remove_esIdempotente() {
        when(productFavoriteRepository.deleteByClientAndProduct(CLIENT_ID, 10L)).thenReturn(0);
        assertDoesNotThrow(() -> service.remove(CLIENT_ID, 10L));
    }
}
