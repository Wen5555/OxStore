package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.controller.agent.AgentDiscoveryController;
import com.team.shop.security.JwtUtil;
import com.team.shop.service.AgentAdminStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_admin_status;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=agent-admin-status-integration-0123456789abcdef",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=status-test-credential", "agent.merchant-id=test-merchant",
        "agent.public-base-url=https://shop.example.com/", "agent.release-stage=1"})
class AgentAdminStatusIntegrationTest {
    @Autowired TestRestTemplate http;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private ResponseEntity<String> get(String path, String credential) {
        HttpHeaders headers = new HttpHeaders();
        if (credential != null) headers.setBearerAuth(credential);
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    @Test void onlySellerJwtCanReadDiagnostics() {
        for (String path : List.of("/api/admin/agent/config", "/api/admin/agent/status")) {
            assertEquals(401, get(path, null).getStatusCode().value());
            assertEquals(401, get(path, "invalid").getStatusCode().value());
            assertEquals(401, get(path, "status-test-credential").getStatusCode().value());
            assertEquals(403, get(path, jwt.generate(2L, "CUSTOMER", "buyer")).getStatusCode().value());
        }
        // Never relax merchant discovery just to support the browser's admin page.
        assertEquals(401, get("/.well-known/acp.json", null).getStatusCode().value());
        assertEquals(401, get("/.well-known/acp.json", jwt.generate(1L, "SELLER", "admin")).getStatusCode().value());
    }

    @Test void sellerSeesRealLoopbackProbeAndNoCredentialOrDatabaseWrites() throws Exception {
        List<String> tables = List.of("product", "shop_order", "order_item", "agent_checkout_session", "agent_idempotency_record");
        List<Long> before = tables.stream().map(t -> db.queryForObject("select count(*) from " + t, Long.class)).toList();
        for (String path : List.of("/api/admin/agent/config", "/api/admin/agent/status")) {
            ResponseEntity<String> response = get(path, jwt.generate(1L, "SELLER", "admin"));
            assertEquals(200, response.getStatusCode().value());
            assertFalse(response.toString().contains("status-test-credential"));
            assertNull(response.getHeaders().getFirst("Authorization"));
            JsonNode data = json.readTree(response.getBody()).get("data");
            assertEquals("https://shop.example.com", data.get("publicBaseUrl").asText());
            assertEquals(1, data.get("releaseStage").asInt());
            assertTrue(data.get("merchantKeyConfigured").asBoolean());
            assertEquals("acp", data.path("discovery").path("protocol").path("name").asText());
            assertEquals("", data.path("discovery").path("endpoints").path("carts").asText());
            assertTrue(data.path("lastProbe").path("success").asBoolean(), response.getBody());
            assertEquals(200, data.path("lastProbe").path("httpStatus").asInt());
            assertDoesNotThrow(() -> java.time.Instant.parse(data.path("lastProbe").path("checkedAt").asText()));
        }
        assertEquals(before, tables.stream().map(t -> db.queryForObject("select count(*) from " + t, Long.class)).toList());
    }

    @Test void missingCredentialAndUnavailableServiceReturnSafeFailure() {
        var discovery = new AgentDiscoveryController("https://shop.example.com", 1);
        var environment = new MockEnvironment().withProperty("local.server.port", "0");
        var absent = new AgentAdminStatusService(discovery, json, environment, "").inspect();
        assertFalse(absent.merchantKeyConfigured());
        assertFalse(absent.lastProbe().success());
        var offline = new AgentAdminStatusService(discovery, json, environment, "never-return-this").inspect();
        assertFalse(offline.lastProbe().success());
        assertFalse(offline.toString().contains("never-return-this"));
        assertNotNull(offline.lastProbe().checkedAt());
    }
}
