package com.apiproject.services;

import com.apiproject.DTOs.General.ShPurchaseItemRequestDTO;
import com.apiproject.DTOs.General.ShPurchaseRequestDTO;
import com.apiproject.DTOs.General.ShPurchaseResponseDTO;
import com.apiproject.entities.admin.SecondHandCupon;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.client.UserClient;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.entities.general.ShSale;
import com.apiproject.entities.general.ShSalesItem;
import com.apiproject.repositories.admin.SecondHandCuponRepository;
import com.apiproject.repositories.client.ClientRepository;
import com.apiproject.repositories.client.PaymentCardRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import com.apiproject.repositories.general.ShSaleItemRepository;
import com.apiproject.repositories.general.ShSaleRepository;
import com.apiproject.services.admin.SecondHandCuponService;
import com.apiproject.services.general.SalesCacheInvalidator;
import com.apiproject.services.general.ShSaleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Compra de segunda mano con cupon: descuento solo a productos elegibles, canje unico y stock. */
@ExtendWith(MockitoExtension.class)
class ShSalePurchaseCouponTest {

    private static final long CLIENT_ID = 5L;
    private static final long ADMIN_ID = 7L;

    @Mock private SecondHandProductRepository secondHandProductRepository;
    @Mock private ShSaleRepository shSaleRepository;
    @Mock private ShSaleItemRepository shSaleItemRepository;
    @Mock private ClientRepository clientRepository;
    @Mock private PaymentCardRepository paymentCardRepository;
    @Mock private SecondHandCuponService secondHandCuponService;
    @Mock private SecondHandCuponRepository secondHandCuponRepository;

    @Mock private ApplicationEventPublisher eventPublisher;

    @Mock private SalesCacheInvalidator salesCacheInvalidator;

    @InjectMocks private ShSaleService shSaleService;

    private static SecondHandProduct product(long id, String price, int stock) {
        UserAdmin admin = new UserAdmin();
        admin.setId(ADMIN_ID);
        SecondHandProduct p = new SecondHandProduct();
        p.setId(id);
        p.setName("SH" + id);
        p.setPrice(new BigDecimal(price));
        p.setStock(stock);
        p.setActive(true);
        p.setUserAdmin(admin);
        return p;
    }

    private void clientWithCard() {
        UserClient client = new UserClient();
        client.setId(CLIENT_ID);
        when(clientRepository.findById(CLIENT_ID)).thenReturn(Optional.of(client));
        when(paymentCardRepository.existsByUserClientIdAndActiveTrue(CLIENT_ID)).thenReturn(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void cupon_descuentaSoloElProductoElegible_yCanjeaUnaVez() {
        clientWithCard();
        SecondHandProduct bici = product(1L, "100.00", 3);
        SecondHandProduct casco = product(2L, "40.00", 3);
        when(secondHandProductRepository.findAllByIdInForUpdate(anyList())).thenReturn(List.of(bici, casco));
        // 10 % solo para la bici
        SecondHandCuponService.CouponResolution resolution =
                new SecondHandCuponService.CouponResolution(9L, new BigDecimal("10.00"), ADMIN_ID, List.of(1L));
        when(secondHandCuponService.resolveForCart(eq("BICI10"), eq(CLIENT_ID), anyList(), any())).thenReturn(resolution);
        SecondHandCupon cupon = new SecondHandCupon();
        cupon.setId(9L);
        when(secondHandCuponRepository.getReferenceById(9L)).thenReturn(cupon);
        when(shSaleRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<ShSale> sales = inv.getArgument(0);
            long id = 200;
            for (ShSale s : sales) s.setId(id++);
            return sales;
        });

        ShPurchaseResponseDTO response = shSaleService.purchase(new ShPurchaseRequestDTO(CLIENT_ID, "BICI10", List.of(
                new ShPurchaseItemRequestDTO(1L, 1),
                new ShPurchaseItemRequestDTO(2L, 2))), CLIENT_ID);

        // 100 + 2x40 = 180; descuento 10 % de 100 = 10 -> 170
        assertEquals(0, new BigDecimal("180.00").compareTo(response.originalTotal()));
        assertEquals(0, new BigDecimal("10.00").compareTo(response.discountApplied()));
        assertEquals(0, new BigDecimal("170.00").compareTo(response.totalAmount()));

        ArgumentCaptor<List<ShSalesItem>> captor = ArgumentCaptor.forClass(List.class);
        verify(shSaleItemRepository).saveAll(captor.capture());
        List<ShSalesItem> items = captor.getValue();
        ShSalesItem biciItem = items.stream().filter(i -> i.getShProduct().getId() == 1L).findFirst().orElseThrow();
        ShSalesItem cascoItem = items.stream().filter(i -> i.getShProduct().getId() == 2L).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("10.00").compareTo(biciItem.getDiscount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(cascoItem.getDiscount()));

        // stock descontado y cupon canjeado una sola vez por compra
        assertEquals(2, bici.getStock());
        assertEquals(1, casco.getStock());
        verify(secondHandCuponService, times(1)).redeem(resolution);
        verify(secondHandCuponService, times(1)).registerUsage(any());
    }

    @Test
    void stockInsuficiente_409_sinGuardarNiCanjear() {
        clientWithCard();
        when(secondHandProductRepository.findAllByIdInForUpdate(anyList())).thenReturn(List.of(product(1L, "100.00", 1)));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> shSaleService.purchase(
                new ShPurchaseRequestDTO(CLIENT_ID, null, List.of(new ShPurchaseItemRequestDTO(1L, 2))), CLIENT_ID));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(shSaleRepository, never()).saveAll(anyList());
        verify(secondHandCuponService, never()).redeem(any());
    }

    @Test
    void sinTarjetaActiva_402() {
        UserClient client = new UserClient();
        client.setId(CLIENT_ID);
        when(clientRepository.findById(CLIENT_ID)).thenReturn(Optional.of(client));
        when(paymentCardRepository.existsByUserClientIdAndActiveTrue(CLIENT_ID)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> shSaleService.purchase(
                new ShPurchaseRequestDTO(CLIENT_ID, null, List.of(new ShPurchaseItemRequestDTO(1L, 1))), CLIENT_ID));

        assertEquals(HttpStatus.PAYMENT_REQUIRED, ex.getStatusCode());
        verifyNoInteractions(secondHandProductRepository);
    }
}
