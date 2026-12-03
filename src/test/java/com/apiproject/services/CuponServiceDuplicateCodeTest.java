package com.apiproject.services;

import com.apiproject.DTOs.Admin.CuponRequestDTO;
import com.apiproject.repositories.admin.CuponRepository;
import com.apiproject.services.admin.CuponService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** La compra busca el cupon solo por codigo: un codigo repetido (en cualquier tienda) se rechaza con 409. */
@ExtendWith(MockitoExtension.class)
class CuponServiceDuplicateCodeTest {

    @Mock private CuponRepository cuponRepository;
    @InjectMocks private CuponService service;

    @Test
    void create_codigoYaExistente_409SinGuardar() {
        when(cuponRepository.existsByCuponCodeIgnoreCase("PROMO10")).thenReturn(true);
        CuponRequestDTO request = new CuponRequestDTO(
                "PROMO10",LocalDateTime.now().plusDays(5), BigDecimal.TEN, 5, List.of(1L), null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.create(request, 7L));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(cuponRepository, never()).save(any());
    }
}
