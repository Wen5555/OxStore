package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.cart.AgentCartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * DEF-AG-002: every error from an Agent endpoint uses the four-field ACP body, including the ones raised before any
 * controller is chosen (unknown sub-path, wrong method, wrong content type) and unhandled failures. Web paths keep
 * the {code, message, data} envelope.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_error_envelope;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=envelope-test-key", "agent.merchant-id=envelope-merchant",
        "agent.public-base-url=https://shop.example.com/"})
@AutoConfigureMockMvc
class AgentErrorEnvelopeIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @SpyBean private AgentCartService carts;

    @Test
    void unknownSubPathsAreAnsweredWithTheAcpBody() throws Exception {
        for (String path : new String[]{"/carts/foo/bar/baz", "/api/agent/nonexistent", "/checkout_sessions/a/b/c"}) {
            assertAcp(send(agent(HttpMethod.GET, path)), 404, "invalid_request", "NOT_FOUND", "$.path");
        }
    }

    @Test
    void unsupportedMethodsAreAnsweredWithTheAcpBody() throws Exception {
        assertAcp(send(agent(HttpMethod.DELETE, "/carts/cart_x")), 405, "invalid_request", "METHOD_NOT_ALLOWED", "$.method");
        assertAcp(send(agent(HttpMethod.DELETE, "/checkout_sessions/cs_x")), 405,
                "invalid_request", "METHOD_NOT_ALLOWED", "$.method");
    }

    @Test
    void aWrongContentTypeIsAnsweredWithTheAcpBody() throws Exception {
        assertAcp(send(agent(HttpMethod.POST, "/carts").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("text/plain").content("x")),
                400, "invalid_request", "INVALID_PARAMS", "$");
    }

    @Test
    void anUnhandledFailureIsAProcessingErrorThatLeaksNothing() throws Exception {
        doThrow(new IllegalStateException("SELECT secret FROM internals")).when(carts).get(any(), any());

        JsonNode body = assertAcp(send(agent(HttpMethod.GET, "/carts/cart_x")),
                500, "processing_error", "INTERNAL_ERROR", "$");

        assertFalse(body.toString().contains("secret"), body.toString());
    }

    @Test
    void webPathsKeepTheirOwnEnvelope() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                MockMvcRequestBuilders.get("/api/products/1/nothing/here"),
                MockMvcRequestBuilders.delete("/api/auth/login")}) {
            JsonNode body = json.readTree(send(request).getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertEquals(Set.of("code", "message", "data"), fields(body), body.toString());
        }
    }

    private MockHttpServletRequestBuilder agent(HttpMethod method, String path) {
        return MockMvcRequestBuilders.request(method, path)
                .header("Authorization", "Bearer envelope-test-key").header("API-Version", "2026-11-19");
    }

    private MvcResult send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn();
    }

    private JsonNode assertAcp(MvcResult result, int status, String type, String code, String param) throws Exception {
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(status, result.getResponse().getStatus(), content);
        JsonNode body = json.readTree(content);
        assertEquals(Set.of("type", "code", "message", "param"), fields(body), content);
        assertEquals(type, body.get("type").asText(), content);
        assertEquals(code, body.get("code").asText(), content);
        assertEquals(param, body.get("param").asText(), content);
        assertFalse(body.get("message").asText().isBlank(), content);
        return body;
    }

    private Set<String> fields(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
