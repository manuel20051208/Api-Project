package com.apiproject.services;

import com.apiproject.DTOs.Admin.BasicCouponRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.Admin.CuponRequestDTO;
import com.apiproject.entities.admin.Cupon;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.Product;
import com.apiproject.repositories.admin.CuponRepository;
import com.apiproject.repositories.admin.CuponUsedByClientsRepository;
import com.apiproject.repositories.admin.ProductCuponRepository;
import com.apiproject.repositories.admin.ProductCuponToAClientRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.general.ProductRepository;
import com.apiproject.services.admin.CuponService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CuponBasicServiceTest {
    @Mock CuponRepository cuponRepository;
    @Mock CuponUsedByClientsRepository cuponUsedByClientsRepository;
    @Mock UserRepository userRepository;
    @Mock ProductRepository productRepository;
    @Mock ProductCuponRepository productCuponRepository;
    @Mock ProductCuponToAClientRepository assignmentRepository;
    @InjectMocks CuponService service;

    private BasicCouponRequestDTO valid() {
        return new BasicCouponRequestDTO("BASICO10", LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(1), BigDecimal.TEN);
    }

    private void bad(BasicCouponRequestDTO request) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.createBasic(request, 1L));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertNotNull(ex.getReason());
        verify(cuponRepository, never()).save(any());
    }

    @Test void createBasic_ok() {
        when(userRepository.getReferenceById(1L)).thenReturn(UserAdmin.builder().id(1L).build());
        when(cuponRepository.save(any(Cupon.class))).thenAnswer(inv -> {
            Cupon c = inv.getArgument(0);
            c.setId(3L);
            return c;
        });
        var response = service.createBasic(valid(), 1L);
        ArgumentCaptor<Cupon> captor = ArgumentCaptor.forClass(Cupon.class);
        verify(cuponRepository).save(captor.capture());
        assertTrue(captor.getValue().isAppliesToAll());
        assertNull(captor.getValue().getQuantity());
        assertEquals(3L, response.id());
        assertTrue(response.appliesToAll());
        assertEquals(List.of(), response.productIds());
        verifyNoInteractions(productCuponRepository);
    }

    @Test void createBasic_codigoVacio_400() { bad(new BasicCouponRequestDTO(" ", valid().startDate(), valid().endDate(), BigDecimal.TEN)); }
    @Test void createBasic_codigoLargo_400() { bad(new BasicCouponRequestDTO("ABCDEFGHIJKLMNOP", valid().startDate(), valid().endDate(), BigDecimal.TEN)); }
    @Test void createBasic_inicioNulo_400() { bad(new BasicCouponRequestDTO("OK", null, valid().endDate(), BigDecimal.TEN)); }
    @Test void createBasic_finNulo_400() { bad(new BasicCouponRequestDTO("OK", valid().startDate(), null, BigDecimal.TEN)); }
    @Test void createBasic_finPasado_400() { bad(new BasicCouponRequestDTO("OK", LocalDateTime.now().minusDays(2), LocalDateTime.now().minusDays(1), BigDecimal.TEN)); }
    @Test void createBasic_finAntesDeInicio_400() { bad(new BasicCouponRequestDTO("OK", LocalDateTime.now().plusDays(3), LocalDateTime.now().plusDays(2), BigDecimal.TEN)); }
    @Test void createBasic_descuentoCero_400() { bad(new BasicCouponRequestDTO("OK", valid().startDate(), valid().endDate(), BigDecimal.ZERO)); }
    @Test void createBasic_descuentoMayorA100_400() { bad(new BasicCouponRequestDTO("OK", valid().startDate(), valid().endDate(), BigDecimal.valueOf(101))); }

    @Test void createBasic_codigoDuplicado_409() {
        when(cuponRepository.existsByCuponCodeIgnoreCase("BASICO10")).thenReturn(true);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.createBasic(valid(), 1L));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(cuponRepository, never()).save(any());
    }

    private Cupon basic() {
        Cupon c = new Cupon();
        c.setId(3L);
        c.setCuponCode("BASICO10");
        c.setCuponDateLimit(LocalDateTime.now().plusDays(1));
        c.setDiscount(BigDecimal.TEN);
        c.setAppliesToAll(true);
        c.setUserAdmin(UserAdmin.builder().id(1L).build());
        return c;
    }

    @Test void resolveForCart_inicioFuturo_409() {
        Cupon c = basic();
        c.setStartDate(LocalDateTime.now().plusHours(1));
        when(cuponRepository.lockByCode("BASICO10")).thenReturn(Optional.of(c));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.resolveForCart("BASICO10", 5L, List.of(10L), id -> 1L));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("El cupon aun no esta vigente", ex.getReason());
    }

    @Test void resolveForCart_basicSoloSuTienda() {
        when(cuponRepository.lockByCode("BASICO10")).thenReturn(Optional.of(basic()));
        var result = service.resolveForCart("BASICO10", 5L, List.of(10L, 20L, 11L),
                id -> id.equals(20L) ? 2L : 1L);
        assertEquals(List.of(10L, 11L), result.elegibleProductIds());
        verifyNoInteractions(productCuponRepository);
    }

    @Test void assignBasic_409() {
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(basic()));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.assignToClients(new CuponAssignmentRequestDTO(3L, List.of(5L), false, 1), 1L));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test void updateConProductosVuelveAvanzado() {
        Cupon c = basic();
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(c));
        Product p = new Product();
        p.setUserAdmin(UserAdmin.builder().id(1L).build());
        when(productRepository.findById(10L)).thenReturn(Optional.of(p));
        when(productRepository.getReferenceById(10L)).thenReturn(p);
        when(productCuponRepository.findProductIdsByCuponId(3L)).thenReturn(List.of(10L));
        var request = new CuponRequestDTO("BASICO10", LocalDateTime.now().plusDays(2),
                BigDecimal.TEN, 2, List.of(10L), null);
        var response = service.update(3L, request, 1L);
        assertFalse(c.isAppliesToAll());
        assertFalse(response.appliesToAll());
        verify(productCuponRepository).saveAll(any());
    }

    @Test void updateBasic_cambiaFechasYPorcentajeSinVolverseAvanzado() {
        Cupon c = basic();
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(c));
        LocalDateTime fin = LocalDateTime.now().plusDays(10);
        var response = service.updateBasic(3L,
                new BasicCouponRequestDTO("NUEVO20", LocalDateTime.now(), fin, BigDecimal.valueOf(20)), 1L);
        assertTrue(c.isAppliesToAll());
        assertTrue(response.appliesToAll());
        assertEquals("NUEVO20", c.getCuponCode());
        assertEquals(fin, c.getCuponDateLimit());
        assertEquals(0, BigDecimal.valueOf(20).compareTo(c.getDiscount()));
        verify(productCuponRepository, never()).saveAll(any());
    }

    @Test void updateBasic_cuponAvanzado_409() {
        Cupon c = basic();
        c.setAppliesToAll(false);
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(c));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.updateBasic(3L, valid(), 1L));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test void updateBasic_cuponAjeno_noLoEdita() {
        Cupon c = basic();
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(c));
        assertThrows(RuntimeException.class, () -> service.updateBasic(3L, valid(), 99L));
        assertEquals("BASICO10", c.getCuponCode());
    }
}
