package com.apiproject.services;

import com.apiproject.DTOs.Admin.BasicCouponRequestDTO;
import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.Admin.SecondHandCuponRequestDTO;
import com.apiproject.DTOs.Admin.SecondHandCuponResponseDTO;
import com.apiproject.entities.admin.SecondHandCupon;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.repositories.admin.SecondHandCuponRepository;
import com.apiproject.repositories.admin.SecondHandProductCuponRepository;
import com.apiproject.repositories.admin.ShCuponUsedByClientsRepository;
import com.apiproject.repositories.admin.ShProductCuponToAClientRepository;
import com.apiproject.repositories.admin.UserRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import com.apiproject.services.admin.SecondHandCuponService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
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
class SecondHandBasicCouponTest {
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock SecondHandCuponRepository cupons;
    @Mock SecondHandProductCuponRepository links;
    @Mock ShCuponUsedByClientsRepository uses;
    @Mock ShProductCuponToAClientRepository assignments;
    @Mock UserRepository users;
    @Mock ClientRepository clients;
    @Mock SecondHandProductRepository products;
    @InjectMocks SecondHandCuponService service;

    private static final long OWNER = 7L;

    private static UserAdmin owner() {
        UserAdmin admin = new UserAdmin();
        admin.setId(OWNER);
        return admin;
    }

    private static BasicCouponRequestDTO basic() {
        return new BasicCouponRequestDTO(" SH10 ", LocalDateTime.now().minusDays(1),
                LocalDateTime.now().plusDays(2), BigDecimal.TEN);
    }

    private static SecondHandCupon coupon(boolean all) {
        SecondHandCupon coupon = new SecondHandCupon();
        coupon.setId(9L);
        coupon.setShCuponCode("SH10");
        coupon.setUserAdmin(owner());
        coupon.setCuponDateLimit(LocalDateTime.now().plusDays(2));
        coupon.setDiscount(BigDecimal.TEN);
        coupon.setAppliesToAll(all);
        return coupon;
    }

    @Test
    void createBasicCreatesPublicUnlimitedCouponWithoutLinks() {
        when(users.getReferenceById(OWNER)).thenReturn(owner());
        when(cupons.save(any())).thenAnswer(invocation -> {
            SecondHandCupon entity = invocation.getArgument(0);
            entity.setId(9L);
            return entity;
        });

        SecondHandCuponResponseDTO response = service.createBasic(basic(), OWNER);

        assertEquals("SH10", response.shCuponCode());
        assertTrue(response.appliesToAll());
        assertTrue(response.active());
        assertNull(response.quantity());
        assertEquals(List.of(), response.shProductIds());
        assertNotNull(response.startDate());
        verifyNoInteractions(links);
    }

    @Test
    void createBasicRejectsInvalidFieldsWith400() {
        BasicCouponRequestDTO[] invalid = {
                new BasicCouponRequestDTO(" ", LocalDateTime.now(), LocalDateTime.now().plusDays(1), BigDecimal.TEN),
                new BasicCouponRequestDTO("1234567890123456", LocalDateTime.now(), LocalDateTime.now().plusDays(1), BigDecimal.TEN),
                new BasicCouponRequestDTO("OK", null, LocalDateTime.now().plusDays(1), BigDecimal.TEN),
                new BasicCouponRequestDTO("OK", LocalDateTime.now(), null, BigDecimal.TEN),
                new BasicCouponRequestDTO("OK", LocalDateTime.now().plusDays(2), LocalDateTime.now().plusDays(1), BigDecimal.TEN),
                new BasicCouponRequestDTO("OK", LocalDateTime.now(), LocalDateTime.now().minusDays(1), BigDecimal.TEN),
                new BasicCouponRequestDTO("OK", LocalDateTime.now(), LocalDateTime.now().plusDays(1), BigDecimal.ZERO),
                new BasicCouponRequestDTO("OK", LocalDateTime.now(), LocalDateTime.now().plusDays(1), BigDecimal.valueOf(101))
        };
        for (BasicCouponRequestDTO request : invalid) {
            ResponseStatusException error = assertThrows(ResponseStatusException.class,
                    () -> service.createBasic(request, OWNER));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verifyNoInteractions(cupons);
    }

    @Test
    void createBasicRejectsDuplicateGloballyWith409() {
        when(cupons.existsByShCuponCodeIgnoreCase("SH10")).thenReturn(true);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.createBasic(basic(), OWNER));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(cupons, never()).save(any());
    }

    @Test
    void futureStartDateRejectsCartUsage() {
        SecondHandCupon coupon = coupon(true);
        coupon.setStartDate(LocalDateTime.now().plusDays(1));
        when(cupons.lockByCode("SH10")).thenReturn(Optional.of(coupon));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.resolveForCart("SH10", 4L, List.of(1L), ignored -> OWNER));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("El cupon aun no esta vigente", error.getReason());
    }

    @Test
    void basicCouponAppliesOnlyToItsOwnersProducts() {
        SecondHandCupon coupon = coupon(true);
        when(cupons.lockByCode("SH10")).thenReturn(Optional.of(coupon));
        SecondHandCuponService.CouponResolution resolved = service.resolveForCart(
                "SH10", 4L, List.of(1L, 2L), id -> id == 1L ? OWNER : 8L);
        assertEquals(List.of(1L), resolved.elegibleProductIds());
        verifyNoInteractions(links);
    }

    @Test
    void basicCouponCannotBeAssigned() {
        when(cupons.lockById(9L)).thenReturn(Optional.of(coupon(true)));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.assignToClients(new CuponAssignmentRequestDTO(9L, List.of(4L), false, 1), OWNER));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertTrue(error.getReason().contains("eligiendo productos"));
        verifyNoInteractions(links);
    }

    @Test
    void updateWithProductIdsConvertsBasicCouponToAdvanced() {
        SecondHandCupon coupon = coupon(true);
        when(cupons.lockById(9L)).thenReturn(Optional.of(coupon));
        when(products.findById(1L)).thenReturn(Optional.of(new SecondHandProduct()));
        when(products.existsByIdAndOwner(1L, OWNER)).thenReturn(true);
        when(products.getReferenceById(1L)).thenReturn(new SecondHandProduct());
        when(links.findShProductIdsByCuponId(9L)).thenReturn(List.of(1L));
        SecondHandCuponRequestDTO request = new SecondHandCuponRequestDTO("SH10",
                LocalDateTime.now().plusDays(2), BigDecimal.TEN, null, List.of(1L),
                LocalDateTime.now().plusDays(1));

        SecondHandCuponResponseDTO response = service.update(9L, request, OWNER);

        assertFalse(response.appliesToAll());
        assertFalse(response.active());
        assertEquals(List.of(1L), response.shProductIds());
        verify(links).deleteByCuponId(9L);
        verify(links).saveAll(any());
    }

    @Test
    void updateBasicKeepsCouponBasic() {
        SecondHandCupon coupon = coupon(true);
        when(cupons.lockById(9L)).thenReturn(Optional.of(coupon));
        LocalDateTime end = LocalDateTime.now().plusDays(9);

        SecondHandCuponResponseDTO response = service.updateBasic(9L,
                new BasicCouponRequestDTO("SH25", LocalDateTime.now(), end, BigDecimal.valueOf(25)), OWNER);

        assertTrue(response.appliesToAll());
        assertEquals("SH25", coupon.getShCuponCode());
        assertEquals(end, coupon.getCuponDateLimit());
        verify(links, never()).saveAll(any());
    }

    @Test
    void updateBasicOnAdvancedCoupon409() {
        when(cupons.lockById(9L)).thenReturn(Optional.of(coupon(false)));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.updateBasic(9L, basic(), OWNER)).getStatusCode().value());
    }
}
