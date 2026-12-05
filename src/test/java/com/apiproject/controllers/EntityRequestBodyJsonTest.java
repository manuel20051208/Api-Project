package com.apiproject.controllers;

import com.apiproject.DTOs.Admin.CuponAssignmentRequestDTO;
import com.apiproject.DTOs.General.PurchaseRequestDTO;
import com.apiproject.entities.general.Product;
import com.apiproject.entities.general.SecondHandProduct;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regresion: con Jackson 3 el @AllArgsConstructor de Lombok se usaba como creator de las
 * entidades que llegan por @RequestBody; si el front no mandaba un primitivo (active) el
 * body fallaba con 400 y no se podia crear ni editar productos desde el inventario.
 */
@SpringBootTest
class EntityRequestBodyJsonTest {

    /** El mismo mapper que usa Spring MVC para leer los @RequestBody. */
    @Autowired private JsonMapper jsonMapper;

    @Test
    void productFromInventoryFormWithoutActive() {
        // Lo que manda el front en PUT /api/product/update/{id} (y POST /saveProduct).
        String body = """
                {"name":"Camisa","price":20,"stock":1993,"category":"Ropa",
                 "description":null,"userAdmin":{"id":1}}
                """;

        Product product = jsonMapper.readValue(body, Product.class);

        assertEquals("Camisa", product.getName());
        assertEquals(0, new BigDecimal("20").compareTo(product.getPrice()));
        assertEquals(1993, product.getStock());
        assertTrue(product.isActive(), "sin 'active' en el body queda el default true de la entidad");
        assertNull(product.getUserAdmin(), "userAdmin es @JsonIgnore: no se toma del body");
    }

    @Test
    void secondHandProductWithMinimalBody() {
        assertDoesNotThrow(() -> jsonMapper.readValue("{\"name\":\"Bici\",\"price\":50}", SecondHandProduct.class));
    }

    @Test
    void recordWithMissingPrimitiveUsesDefault() {
        CuponAssignmentRequestDTO dto = jsonMapper.readValue(
                "{\"cuponId\":5,\"clientIds\":[7],\"usageLimit\":null}", CuponAssignmentRequestDTO.class);

        assertFalse(dto.assignToAll(), "assignToAll ausente = false, no 400");
        assertEquals(5L, dto.cuponId());
    }

    @Test
    void recordsStillUseTheirConstructor() {
        PurchaseRequestDTO dto = jsonMapper.readValue(
                "{\"clientId\":3,\"userId\":[1],\"items\":[],\"cuponCode\":\"X\"}", PurchaseRequestDTO.class);

        assertEquals(3L, dto.clientId());
        assertEquals(List.of(1L), dto.userId());
        assertEquals("X", dto.cuponCode());
    }
}
