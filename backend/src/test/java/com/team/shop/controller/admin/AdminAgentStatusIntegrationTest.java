package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DEF-AG-001: the back-office page reads Agent+ status through a seller-JWT endpoint, never through the keyed
 * /.well-known/acp.json, and the merchant key never leaves the server.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin_agent_status_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-id=status-merchant", "agent.public-base-url=https://shop.example.com",
        "agent.release-stage=1"})
@AutoConfigureMockMvc
class AdminAgentStatusIntegrationTest {
    private static final String SECRET = "STATUS-SECRET-KEY-5c2e";
    private static final String STATUS = "/api/admin/agent/status";

    /** Not in the annotation: the Spring test framework logs @SpringBootTest properties. */
    @DynamicPropertySource
    static void key(DynamicPropertyRegistry registry) {
        registry.add("agent.merchant-api-key", () -> SECRET);
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private String sellerToken() throws Exception {
        String body = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body).path("data").path("token").asText();
    }

    private String customerToken() throws Exception {
        String name = "status" + (System.nanoTime() % 1_000_000);
        String phone = "13" + String.format("%09d", Math.floorMod(System.nanoTime(), 1_000_000_000L));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + name + "\",\"password\":\"customer-pass-8\",\"phone\":\"" + phone + "\"}"));
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + name + "\",\"password\":\"customer-pass-8\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body).path("data").path("token").asText();
    }

    @Test
    void anonymousAndBuyerAreRefused() throws Exception {
        mvc.perform(get(STATUS)).andExpect(status().isUnauthorized());
        String buyer = customerToken();
        int code = mvc.perform(get(STATUS).header("Authorization", "Bearer " + buyer)).andReturn().getResponse().getStatus();
        assertTrue(code == 401 || code == 403, "a buyer token must not read Agent status, got " + code);
    }

    @Test
    void sellerReadsDiscoveryAndSelfCheckWithoutTheKey() throws Exception {
        String raw = mvc.perform(get(STATUS).header("Authorization", "Bearer " + sellerToken()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(raw.contains(SECRET), "the merchant key must never be returned");

        JsonNode data = json.readTree(raw).path("data");
        assertEquals("https://shop.example.com/.well-known/acp.json", data.path("discoveryUrl").asText());
        assertEquals("https://shop.example.com", data.path("publicBaseUrl").asText());
        assertEquals(1, data.path("releaseStage").asInt());
        assertEquals("status-merchant", data.path("merchantId").asText());
        assertTrue(data.path("merchantKeyConfigured").asBoolean());
        assertFalse(data.path("deepseek").path("configured").asBoolean());
        assertEquals("deepseek", data.path("deepseek").path("provider").asText());
        assertEquals("deepseek-chat", data.path("deepseek").path("model").asText());
        assertFalse(data.path("sandboxFaultInjectionEnabled").asBoolean());
        assertTrue(data.path("allChecksPassed").asBoolean(), raw);
        assertEquals(3, data.path("checks").size());
        // MockMvc has no listening port, so the loopback self-check cannot succeed here (the real-port test covers it),
        // but its verdict must be present, must not leak anything and must not decide allChecksPassed.
        assertTrue(data.has("lastProbe"));
        assertFalse(data.path("lastProbe").path("success").asBoolean());
        assertFalse(data.path("lastProbe").path("message").asText().isBlank());
        assertEquals("acp", data.path("discovery").path("protocol").path("name").asText());
        assertEquals("https://shop.example.com/api/agent/feed",
                data.path("discovery").path("endpoints").path("product_feed").asText());
        assertEquals("", data.path("discovery").path("endpoints").path("carts").asText(), "stage 2 is not open yet");
    }

    @Test
    void theKeyedDiscoveryDocumentStillRequiresTheKey() throws Exception {
        mvc.perform(get("/.well-known/acp.json")).andExpect(status().isUnauthorized());
        mvc.perform(get("/.well-known/acp.json").header("Authorization", "Bearer " + sellerToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void statusIsReadOnly() throws Exception {
        int code = mvc.perform(post(STATUS).header("Authorization", "Bearer " + sellerToken())).andReturn().getResponse().getStatus();
        assertTrue(code == 405 || code == 404, "POST must not be accepted, got " + code);
    }
}
