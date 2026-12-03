package com.apiproject.services;

import com.apiproject.DTOs.Admin.BasicCouponRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.Admin.ServiceCuponRequestDTO;
import com.apiproject.entities.admin.ServiceCupon;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.repositories.admin.ServiceCuponRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.services.admin.ServiceCuponService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServiceCuponBasicTest {
    @Mock ServiceCuponRepository repository;
    @Mock UserRepository users;
    @InjectMocks ServiceCuponService service;

    private BasicCouponRequestDTO basic() {
        return new BasicCouponRequestDTO("BASICO", LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(2), BigDecimal.TEN);
    }

    @Test
    void basicCreatesPublicUnlimitedCoupon() {
        when(repository.save(any(ServiceCupon.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var response = service.createBasic(basic(), 7L);
        ArgumentCaptor<ServiceCupon> saved = ArgumentCaptor.forClass(ServiceCupon.class);
        verify(repository).save(saved.capture());
        assertTrue(saved.getValue().isAppliesToAll());
        assertNull(saved.getValue().getQuantity());
        assertEquals("BASICO", saved.getValue().getServiceCuponCode());
        assertEquals(basic().startDate().toLocalDate(), saved.getValue().getStartDate().toLocalDate());
        assertTrue(response.active());
        assertTrue(response.appliesToAll());
    }

    @Test
    void basicRejectsInvalidFields() {
        var valid = basic();
        var invalid = List.of(
                new BasicCouponRequestDTO(" ", valid.startDate(), valid.endDate(), valid.discount()),
                new BasicCouponRequestDTO("1234567890123456", valid.startDate(), valid.endDate(), valid.discount()),
                new BasicCouponRequestDTO("X", null, valid.endDate(), valid.discount()),
                new BasicCouponRequestDTO("X", valid.startDate(), null, valid.discount()),
                new BasicCouponRequestDTO("X", valid.startDate(), LocalDateTime.now().minusDays(2), valid.discount()),
                new BasicCouponRequestDTO("X", valid.startDate(), valid.endDate(), BigDecimal.ZERO),
                new BasicCouponRequestDTO("X", valid.startDate(), valid.endDate(), BigDecimal.valueOf(101)));
        for (var request : invalid) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> service.createBasic(request, 7L)).getStatusCode().value());
        }
        verify(repository, never()).save(any());
    }

    @Test
    void basicRejectsDuplicateInSameStore() {
        when(repository.existsCodeForOwner("BASICO", 7L)).thenReturn(true);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.createBasic(basic(), 7L)).getStatusCode().value());
        verify(repository, never()).save(any());
    }

    @Test
    void futureStartDateRejectsValidation() {
        ServiceCupon coupon = new ServiceCupon();
        coupon.setStartDate(LocalDateTime.now().plusDays(1));
        when(repository.findByCodeAndOwner("LUEGO", 7L)).thenReturn(Optional.of(coupon));
        var result = service.validateForOwner("LUEGO", 7L);
        assertFalse(result.valid());
        assertEquals("El cupon aun no esta vigente", result.message());
        verify(repository, never()).findValidForOwner(any(), any(), any());
    }

    @Test
    void validationUsesStoreId() {
        when(repository.findByCodeAndOwner("CODE", 7L)).thenReturn(Optional.empty());
        assertFalse(service.validateForOwner("CODE", 7L).valid());
        verify(repository).findValidForOwner(eq("CODE"), eq(7L), any());
    }

    @Test
    void basicCannotBeAssigned() {
        ServiceCupon coupon = ownedCoupon(true);
        when(repository.lockById(3L)).thenReturn(Optional.of(coupon));
        var request = new CuponAssignmentRequestDTO(3L, List.of(11L), false, 1);
        var error = assertThrows(ResponseStatusException.class,
                () -> service.assignToClients(request, 7L));
        assertEquals(409, error.getStatusCode().value());
        assertTrue(error.getReason().startsWith("Un cupon basico es publico"));
    }

    @Test
    void advancedUpdateMakesCouponAdvanced() {
        ServiceCupon coupon = ownedCoupon(true);
        when(repository.lockById(3L)).thenReturn(Optional.of(coupon));
        var request = new ServiceCuponRequestDTO("EDITADO", LocalDateTime.now().plusDays(3),
                BigDecimal.TEN, 2, LocalDateTime.now().minusHours(1));
        var response = service.update(3L, request, 7L);
        assertFalse(coupon.isAppliesToAll());
        assertFalse(response.appliesToAll());
        assertEquals(request.startDate(), response.startDate());
    }

    @Test
    void updateBasicKeepsCouponBasic() {
        ServiceCupon coupon = ownedCoupon(true);
        when(repository.lockById(3L)).thenReturn(Optional.of(coupon));
        LocalDateTime end = LocalDateTime.now().plusDays(9);
        var response = service.updateBasic(3L,
                new BasicCouponRequestDTO("NUEVO", LocalDateTime.now(), end, BigDecimal.valueOf(15)), 7L);
        assertTrue(coupon.isAppliesToAll());
        assertTrue(response.appliesToAll());
        assertEquals("NUEVO", coupon.getServiceCuponCode());
        assertEquals(end, coupon.getCuponDateLimit());
    }

    @Test
    void updateBasicOnAdvanced409() {
        ServiceCupon coupon = ownedCoupon(false);
        when(repository.lockById(3L)).thenReturn(Optional.of(coupon));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.updateBasic(3L, basic(), 7L)).getStatusCode().value());
    }

    private ServiceCupon ownedCoupon(boolean basic) {
        UserAdmin owner = new UserAdmin();
        owner.setId(7L);
        ServiceCupon coupon = new ServiceCupon();
        coupon.setId(3L);
        coupon.setUserAdmin(owner);
        coupon.setAppliesToAll(basic);
        coupon.setCuponDateLimit(LocalDateTime.now().plusDays(1));
        coupon.setDiscount(BigDecimal.TEN);
        return coupon;
    }
}
