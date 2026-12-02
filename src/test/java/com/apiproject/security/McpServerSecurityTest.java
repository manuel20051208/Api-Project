package com.apiproject.security;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Servidor MCP (/mcp) con la cadena de filtros real: sin API key o con una mala = 401; con la buena
 * el handshake MCP responde con el nombre del servidor; y la key NO sirve para el resto de la API.
 */
@SpringBootTest(properties = {
        "app.mcp.api-key=" + McpServerSecurityTest.KEY,
        "app.mcp.admin-id=900001"
})
class McpServerSecurityTest {

    static final String KEY = "test-mcp-key-0123456789abcdefghijklmnop";

    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
              "protocolVersion":"2025-06-18","capabilities":{},
              "clientInfo":{"name":"test","version":"1.0"}}}""";

    @Autowired private WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    private MockHttpServletRequestBuilder initialize() {
        return post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .content(INITIALIZE);
    }

    @Test
    void sinApiKey_401() throws Exception {
        assertEquals(401, mvc.perform(initialize()).andReturn().getResponse().getStatus());
    }

    @Test
    void apiKeyIncorrecta_401() throws Exception {
        int status = mvc.perform(initialize().header(McpApiKeyAuthenticationFilter.HEADER, "otra-key"))
                .andReturn().getResponse().getStatus();
        assertEquals(401, status);
    }

    @Test
    void apiKeyCorrecta_elHandshakeMcpResponde() throws Exception {
        MvcResult result = mvc.perform(initialize().header(McpApiKeyAuthenticationFilter.HEADER, KEY)).andReturn();
        String body = result.getResponse().getContentAsString();
        assertEquals(200, result.getResponse().getStatus(), body);
        assertTrue(body.contains("bizadmin-mcp"), body);
    }

    @Test
    void laApiKeyNoSirveParaElRestoDeLaApi() throws Exception {
        // El filtro solo mira /mcp: en otra ruta la key no autentica y la peticion queda anonima.
        int status = mvc.perform(get("/dashboard-controller/get-data-dashboard")
                        .header(McpApiKeyAuthenticationFilter.HEADER, KEY))
                .andReturn().getResponse().getStatus();
        assertEquals(401, status);
    }
}
