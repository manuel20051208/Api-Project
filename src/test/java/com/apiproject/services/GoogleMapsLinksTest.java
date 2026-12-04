package com.apiproject.services;

import com.apiproject.DTOs.General.NearbyStoreDTO;
import com.apiproject.DTOs.General.StoreRouteDTO;
import com.apiproject.DTOs.support.GoogleMapsLinks;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class GoogleMapsLinksTest {
    private static final BigDecimal LAT = new BigDecimal("10.999000");
    private static final BigDecimal LNG = new BigDecimal("-74.806000");

    @Test
    void armaElEnlaceConElModoDeGoogle() {
        String base = "https://www.google.com/maps/dir/?api=1&destination=10.999000,-74.806000&travelmode=";
        assertEquals(base + "driving", GoogleMapsLinks.directions(LAT, LNG, null));
        assertEquals(base + "driving", GoogleMapsLinks.directions(LAT, LNG, "driving"));
        assertEquals(base + "walking", GoogleMapsLinks.directions(LAT, LNG, "walking"));
        assertEquals(base + "bicycling", GoogleMapsLinks.directions(LAT, LNG, "cycling"));
        assertNull(GoogleMapsLinks.directions(null, LNG, null));
    }

    @Test
    void saleEnElJsonDeLasTiendasYLaRuta() {
        JsonMapper json = JsonMapper.builder().build();
        JsonNode store = json.valueToTree(new NearbyStoreDTO(1L, "Tienda", null, null, LAT, LNG, BigDecimal.ONE, 3L));
        assertTrue(store.get("googleMapsUrl").asString().endsWith("travelmode=driving"));
        JsonNode route = json.valueToTree(new StoreRouteDTO(1L, "Tienda", null, LAT, LNG, "walking",
                null, null, null, null));
        assertTrue(route.get("googleMapsUrl").asString().endsWith("travelmode=walking"));
    }
}
