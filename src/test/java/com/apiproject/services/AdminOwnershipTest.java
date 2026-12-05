package com.apiproject.services;

import com.apiproject.DTOs.General.ProductRequestDTO;
import com.apiproject.DTOs.General.ShProductRequestDTO;
import com.apiproject.DTOs.Admin.CuponRequestDTO;
import com.apiproject.DTOs.Admin.SecondHandCuponRequestDTO;
import com.apiproject.entities.admin.Cupon;
import com.apiproject.entities.admin.SecondHandCupon;
import com.apiproject.entities.admin.UserAdmin;
import com.apiproject.entities.general.Product;
import com.apiproject.entities.general.SecondHandProduct;
import com.apiproject.repositories.admin.CuponRepository;
import com.apiproject.repositories.admin.SecondHandCuponRepository;
import com.apiproject.repositories.general.ProductRepository;
import com.apiproject.repositories.general.SecondHandProductRepository;
import com.apiproject.services.admin.CuponService;
import com.apiproject.services.admin.SecondHandCuponService;
import com.apiproject.services.general.ProductService;
import com.apiproject.services.general.SecondHandProductService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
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

/**
 * Un admin no puede editar ni borrar productos/cupones de otro admin: 403 y sin escribir nada.
 * (Clase plana a proposito: surefire excluye clases internas, asi que @Nested no corre.)
 */
@ExtendWith(MockitoExtension.class)
class AdminOwnershipTest {

    private static final long OWNER_ID = 7L;
    private static final long OTHER_ADMIN_ID = 8L;

    @Mock private ProductRepository productRepository;
    @Mock private SecondHandProductRepository secondHandProductRepository;
    @Mock private CuponRepository cuponRepository;
    @Mock private SecondHandCuponRepository secondHandCuponRepository;

    @InjectMocks private ProductService productService;
    @InjectMocks private SecondHandProductService secondHandProductService;
    @InjectMocks private CuponService cuponService;
    @InjectMocks private SecondHandCuponService secondHandCuponService;

    private static UserAdmin owner() {
        UserAdmin admin = new UserAdmin();
        admin.setId(OWNER_ID);
        return admin;
    }

    private static void assertForbidden(Executable call) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, call);
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void editarYBorrarProductoAjeno_403() {
        Product product = new Product();
        product.setId(1L);
        product.setUserAdmin(owner());
        when(productRepository.findById(1L)).thenReturn(Optional.of(product));

        assertForbidden(() -> productService.updateProduct(1L, new ProductRequestDTO(null, null, null, null, null), OTHER_ADMIN_ID));
        assertForbidden(() -> productService.deleteProductSafe(1L, OTHER_ADMIN_ID));
        assertTrue(product.isActive(), "el borrado suave no debe aplicarse");
        verify(productRepository, never()).save(any());
    }

    @Test
    void editarYBorrarProductoSHAjeno_403() {
        SecondHandProduct product = new SecondHandProduct();
        product.setId(1L);
        product.setUserAdmin(owner());
        when(secondHandProductRepository.findById(1L)).thenReturn(Optional.of(product));

        assertForbidden(() -> secondHandProductService.updateProduct(1L, new ShProductRequestDTO(null, null, null, null, null, null, null), OTHER_ADMIN_ID));
        assertForbidden(() -> secondHandProductService.deleteProductSafe(1L, OTHER_ADMIN_ID));
        assertTrue(product.isActive());
        verify(secondHandProductRepository, never()).save(any());
    }

    @Test
    void editarYBorrarCuponAjeno_403() {
        Cupon cupon = new Cupon();
        cupon.setId(3L);
        cupon.setUserAdmin(owner());
        when(cuponRepository.lockById(3L)).thenReturn(Optional.of(cupon));
        CuponRequestDTO request = new CuponRequestDTO(
                "MIO10", LocalDateTime.now().plusDays(3), BigDecimal.TEN, 5, List.of(1L), null);

        assertForbidden(() -> cuponService.update(3L, request, OTHER_ADMIN_ID));
        assertForbidden(() -> cuponService.delete(3L, OTHER_ADMIN_ID));
        assertNull(cupon.getCuponCode(), "no debe copiar campos del request");
        verify(cuponRepository, never()).delete(any());
    }

    @Test
    void editarYBorrarCuponSHAjeno_403() {
        SecondHandCupon cupon = new SecondHandCupon();
        cupon.setId(4L);
        cupon.setUserAdmin(owner());
        when(secondHandCuponRepository.lockById(4L)).thenReturn(Optional.of(cupon));
        SecondHandCuponRequestDTO request = new SecondHandCuponRequestDTO(
                "MIOSH10", LocalDateTime.now().plusDays(3), BigDecimal.TEN, 5, List.of(1L), null);

        assertForbidden(() -> secondHandCuponService.update(4L, request, OTHER_ADMIN_ID));
        assertForbidden(() -> secondHandCuponService.delete(4L, OTHER_ADMIN_ID));
        assertNull(cupon.getShCuponCode());
        verify(secondHandCuponRepository, never()).delete(any());
    }
}
