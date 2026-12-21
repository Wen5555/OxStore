package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real HTTP on a random port: the seller's status request makes the service call its own Agent gateway with the merchant
 * key, so a passing {@code lastProbe} proves authentication, the version check and routing actually work end to end.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:admin_agent_probe_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-id=probe-merchant", "agent.public-base-url=https://shop.example.com",
        "agent.release-stage=1"})
class AdminAgentStatusProbeIntegrationTest {
    private static final String SECRET = "PROBE-IT-SECRET-91d4";

    /** Not in the annotation: the Spring test framework logs @SpringBootTest properties. */
    @DynamicPropertySource
    static void key(DynamicPropertyRegistry registry) {
        registry.add("agent.merchant-api-key", () -> SECRET);
    }

    @LocalServerPort private int port;
    @Autowired private ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theSelfCheckReachesTheGatewayWithTheKeyAndReturnsOnlyAVerdict() throws Exception {
        HttpResponse<String> login = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}")));
        assertEquals(200, login.statusCode());
        String token = json.readTree(login.body()).path("data").path("token").asText();

        HttpResponse<String> status = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/agent/status"))
                .header("Authorization", "Bearer " + token).GET());
        assertEquals(200, status.statusCode());
        assertFalse(status.body().contains(SECRET), "the merchant key must never be returned");

        JsonNode probe = json.readTree(status.body()).path("data").path("lastProbe");
        assertTrue(probe.path("success").asBoolean(), probe.toString());
        assertEquals(200, probe.path("httpStatus").asInt());
        assertTrue(probe.path("checkedAt").asText().endsWith("Z"));
        assertFalse(probe.path("message").asText().isBlank());
        assertEquals(4, probe.size(), "only success, httpStatus, checkedAt and message");
    }
}
