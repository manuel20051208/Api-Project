package com.apiproject.services.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QueryExpansionTest {
    @Test
    void relacionaPalabrasConCategoriasSinAplicarExpansionesArbitrarias() {
        assertTrue(QueryExpansion.categories("Zapatos para correr").contains("calzado"));
        assertTrue(QueryExpansion.categories("teléfono móvil").contains("tecnologia"));
        assertTrue(QueryExpansion.categories("aire acondicionado").contains("climatizacion"));
        assertTrue(QueryExpansion.categories("camisa").contains("vestuario"));
        assertTrue(QueryExpansion.categories("taladro").isEmpty());
        assertTrue(QueryExpansion.categories("zapatoso").isEmpty());
    }
}
