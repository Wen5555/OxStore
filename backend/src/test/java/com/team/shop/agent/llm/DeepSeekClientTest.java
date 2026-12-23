package com.team.shop.agent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.team.shop.agent.config.AgentProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DeepSeekClientTest {
    private static final String SECRET = "sk-deepseek-test-secret-never-log-7f92";

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    private String start(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (Exception ex) {
                try {
                    exchange.sendResponseHeaders(500, -1);
                } catch (IOException ignored) {
                }
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static AgentProperties properties(String baseUrl, String key, int timeoutMs) {
        AgentProperties properties = new AgentProperties();
        properties.getDeepseek().setBaseUrl(baseUrl);
        properties.getDeepseek().setApiKey(key);
        properties.getDeepseek().setModel("deepseek-chat");
        properties.getDeepseek().setTimeoutMs(timeoutMs);
        return properties;
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("x-request-id", "req_header_success_001");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Test
    void callsTheOpenAiCompatibleEndpointAndParsesContentUsageAndRequestId() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String base = start(exchange -> {
            path.set(exchange.getRequestURI().toString());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"id":"body-id","choices":[{"message":{"role":"assistant","content":"标准保温杯采用316不锈钢内胆，保温12小时。"}}],
                     "usage":{"prompt_tokens":123,"completion_tokens":45}}
                    """);
        });
        DeepSeekClient client = new DeepSeekClient(properties(base, SECRET, 2000), new ObjectMapper());

        DeepSeekResult result = client.complete("系统规则", "用户问题");

        assertTrue(result.attempted());
        assertTrue(result.ok());
        assertNull(result.failureReason());
        assertEquals("deepseek", result.provider());
        assertEquals("deepseek-chat", result.model());
        assertEquals("标准保温杯采用316不锈钢内胆，保温12小时。", result.content());
        assertEquals(123, result.promptTokens());
        assertEquals(45, result.completionTokens());
        assertEquals("req_header_success_001", result.requestId());
        assertEquals("/chat/completions", path.get());
        assertEquals("Bearer " + SECRET, authorization.get());
        assertFalse(result.toString().contains(SECRET));

        JsonNode sent = new ObjectMapper().readTree(requestBody.get());
        assertEquals("deepseek-chat", sent.path("model").asText());
        assertEquals(0.2, sent.path("temperature").asDouble(), 0.0001);
        assertFalse(sent.path("stream").asBoolean(true));
        assertEquals(2, sent.path("messages").size());
        assertEquals("system", sent.path("messages").get(0).path("role").asText());
        assertEquals("系统规则", sent.path("messages").get(0).path("content").asText());
        assertEquals("user", sent.path("messages").get(1).path("role").asText());
        assertEquals("用户问题", sent.path("messages").get(1).path("content").asText());
    }

    @Test
    void preservesV1BasePathAndFallsBackToBodyRequestIdWhenHeaderIsAbsent() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        String base = start(exchange -> {
            path.set(exchange.getRequestURI().toString());
            byte[] bytes = """
                    {"id":"body-fallback-id","choices":[{"message":{"content":"可回答"}}],
                     "usage":{"prompt_tokens":9,"completion_tokens":3}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        });
        DeepSeekClient client = new DeepSeekClient(properties(base + "/v1/", SECRET, 2000), new ObjectMapper());

        DeepSeekResult result = client.complete("s", "u");

        assertTrue(result.ok());
        assertEquals("/v1/chat/completions", path.get());
        assertEquals("body-fallback-id", result.requestId());
    }

    @Test
    void maps429And5xxToReadableFailuresWithoutReturningTheSecret() throws Exception {
        String base = start(exchange -> {
            String path = exchange.getRequestURI().getPath();
            int status = path.startsWith("/rate") ? 429 : 503;
            respond(exchange, status, "{\"error\":{\"message\":\"upstream included " + SECRET + "\"}}");
        });

        DeepSeekResult limited = new DeepSeekClient(properties(base + "/rate", SECRET, 2000), new ObjectMapper())
                .complete("s", "u");
        DeepSeekResult unavailable = new DeepSeekClient(properties(base + "/bad", SECRET, 2000), new ObjectMapper())
                .complete("s", "u");

        assertTrue(limited.attempted());
        assertFalse(limited.ok());
        assertEquals("RATE_LIMITED", limited.failureReason());
        assertNull(limited.content());
        assertFalse(limited.toString().contains(SECRET));
        assertTrue(unavailable.attempted());
        assertFalse(unavailable.ok());
        assertEquals("UPSTREAM_ERROR", unavailable.failureReason());
        assertFalse(unavailable.toString().contains(SECRET));
    }

    @Test
    void timeoutIsMappedAndCannotExceedTheHardCap() throws Exception {
        String base = start(exchange -> {
            try {
                Thread.sleep(700);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"too late\"}}]}");
        });
        AgentProperties properties = properties(base, SECRET, 120);
        DeepSeekClient client = new DeepSeekClient(properties, new ObjectMapper());

        assertTimeoutPreemptively(Duration.ofMillis(2500), () -> {
            DeepSeekResult result = client.complete("s", "u");
            assertTrue(result.attempted());
            assertFalse(result.ok());
            assertEquals("TIMEOUT", result.failureReason());
        });

        properties.getDeepseek().setTimeoutMs(999_999);
        assertEquals(7000, client.effectiveTimeoutMs(), "the configured timeout is capped at 7000ms");
    }

    @Test
    void missingKeyDoesNotAttemptAnyNetworkCall() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String base = start(exchange -> {
            calls.incrementAndGet();
            respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"unexpected\"}}]}");
        });
        DeepSeekClient client = new DeepSeekClient(properties(base, "   ", 2000), new ObjectMapper());

        DeepSeekResult result = client.complete("s", "u");

        assertFalse(result.attempted());
        assertFalse(result.ok());
        assertEquals("NOT_CONFIGURED", result.failureReason());
        assertEquals(0, calls.get());
        assertNull(result.content());
    }

    @Test
    void malformedOrEmptySuccessBodyIsAnUpstreamError() throws Exception {
        String base = start(exchange -> respond(exchange, 200, "{\"choices\":[]}"));
        DeepSeekResult result = new DeepSeekClient(properties(base, SECRET, 2000), new ObjectMapper()).complete("s", "u");

        assertTrue(result.attempted());
        assertFalse(result.ok());
        assertEquals("UPSTREAM_ERROR", result.failureReason());
        assertNull(result.content());
    }
}
