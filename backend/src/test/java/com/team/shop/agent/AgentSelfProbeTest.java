package com.team.shop.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The loopback self-check shown on the seller's Agent+ page: right answers, wrong answers, and nothing leaking. */
class AgentSelfProbeTest {
    private static final String KEY = "PROBE-SECRET-KEY-77aa";

    private final AgentSelfProbe probe = new AgentSelfProbe(new ObjectMapper());
    private final Map<String, Object> document = new LinkedHashMap<>(Map.of("protocol", Map.of("name", "acp"), "stage", 1));
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<String> seenAuthorization = new AtomicReference<>();
    private final AtomicReference<String> seenVersion = new AtomicReference<>();
    private final AtomicReference<String> seenPath = new AtomicReference<>();
    private HttpServer server;
    private volatile int status = 200;
    private volatile String body = "{\"protocol\":{\"name\":\"acp\"},\"stage\":1}";
    private volatile String redirectTo;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            seenPath.set(exchange.getRequestURI().getPath());
            seenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            seenVersion.set(exchange.getRequestHeaders().getFirst("API-Version"));
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            if (redirectTo != null) exchange.getResponseHeaders().add("Location", redirectTo);
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private int port() {
        return server.getAddress().getPort();
    }

    @Test
    void passesWhenTheGatewayAnswersWithTheSameDocument() {
        AgentSelfProbe.Result r = probe.run(port(), KEY, document);
        assertTrue(r.success(), r.message());
        assertEquals(200, r.httpStatus());
        assertEquals("/.well-known/acp.json", seenPath.get());
        assertEquals("Bearer " + KEY, seenAuthorization.get());
        assertEquals(AgentProtocol.API_VERSION, seenVersion.get());
        assertTrue(r.checkedAt().endsWith("Z"), "UTC ISO-8601 expected: " + r.checkedAt());
    }

    @Test
    void failsWhenTheDocumentDiffers() {
        body = "{\"protocol\":{\"name\":\"other\"}}";
        AgentSelfProbe.Result r = probe.run(port(), KEY, document);
        assertFalse(r.success());
        assertEquals(200, r.httpStatus());
    }

    @Test
    void reportsTheRealStatusWhenTheGatewayRefuses() {
        status = 401;
        AgentSelfProbe.Result r = probe.run(port(), KEY, document);
        assertFalse(r.success());
        assertEquals(401, r.httpStatus());
    }

    @Test
    void doesNotFollowRedirects() {
        status = 302;
        redirectTo = "http://127.0.0.1:" + port() + "/elsewhere";
        AgentSelfProbe.Result r = probe.run(port(), KEY, document);
        assertFalse(r.success());
        assertEquals(302, r.httpStatus());
        assertEquals(1, requests.get(), "the key must not be sent on to a redirect target");
    }

    @Test
    void withoutAKeyItSendsNothing() {
        for (String missing : new String[] {null, "", "   "}) {
            AgentSelfProbe.Result r = probe.run(port(), missing, document);
            assertFalse(r.success());
            assertNull(r.httpStatus());
        }
        assertEquals(0, requests.get());
    }

    @Test
    void anUnreachableServiceGivesAFixedSentenceWithoutAnyDetail() throws Exception {
        int closed;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = socket.getLocalPort();
        }
        AgentSelfProbe.Result r = probe.run(closed, KEY, document);
        assertFalse(r.success());
        assertNull(r.httpStatus());
        assertFalse(r.message().contains(KEY) || r.message().contains("127.0.0.1") || r.message().contains("Exception"), r.message());
    }

    @Test
    void theResultNeverContainsTheKey() {
        status = 401;
        body = "{\"echo\":\"" + KEY + "\"}";
        AgentSelfProbe.Result r = probe.run(port(), KEY, document);
        assertFalse(r.toString().contains(KEY), "neither message nor anything else may carry the key or the body");
    }
}
