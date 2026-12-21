package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.exception.StateConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * AG-003/AG-004/AG-005：Agent 网关的鉴权、版本、幂等键、重放、冲突、回滚与并发行为。
 * 用独立测试端点验证网关，避免与真实 Cart 接口争用路由；H2 不执行触发器，保留期等数据库规则见 verify_agent_v11_database.py。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_gateway_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=gateway-test-merchant-key",
        "agent.merchant-id=test-merchant"})
@AutoConfigureMockMvc
class AgentGatewayIntegrationTest {
    private static final String KEY = "gateway-test-merchant-key";
    private static final AtomicInteger CART_CALLS = new AtomicInteger();

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @TestConfiguration
    static class Probe {
        @Bean ProbeService probeService() { return new ProbeService(); }
        @Bean ProbeController probeController(ProbeService service, JdbcTemplate jdbc) { return new ProbeController(service, jdbc); }
    }

    @Service
    static class ProbeService {
        @Transactional
        public void fail() { throw new StateConflictException("库存不足", 40905); }
    }

    @RestController
    static class ProbeController {
        private final ProbeService service;
        private final JdbcTemplate jdbc;

        ProbeController(ProbeService service, JdbcTemplate jdbc) {
            this.service = service;
            this.jdbc = jdbc;
        }

        /** 创建购物车：body 含 "bad" 时返回 400；否则写一行并返回 201。 */
        @PostMapping(value = "/carts/_gateway-probe", produces = "application/json")
        public ResponseEntity<String> cart(@RequestBody(required = false) String body) throws Exception {
            CART_CALLS.incrementAndGet();
            if (body != null && body.contains("bad")) {
                return ResponseEntity.badRequest().body("{\"type\":\"invalid_request\",\"code\":\"INVALID_PARAMS\",\"message\":\"x\",\"param\":\"$.a\"}");
            }
            jdbc.update("insert into category(name, parent_id) values (?, null)", "gw-" + UUID.randomUUID());
            Thread.sleep(250);
            return ResponseEntity.status(201).body("{\"id\":\"cart_1\"}");
        }

        /** 业务写入后，由带 @Transactional 的服务抛出 409。 */
        @PostMapping(value = "/carts/boom", produces = "application/json")
        public String boom() {
            jdbc.update("insert into category(name, parent_id) values (?, null)", "gw-boom");
            service.fail();
            return "{}";
        }

        @PostMapping(value = "/checkout_sessions/cs_1/complete", produces = "application/json")
        public String complete() {
            return "{\"id\":\"cs_1\",\"status\":\"completed\",\"order\":{\"id\":\"o-1\",\"checkout_session_id\":\"cs_1\"}}";
        }
    }

    @BeforeEach
    void clean() {
        jdbc.update("delete from agent_idempotency_record");
        jdbc.update("delete from category where name like 'gw-%'");
        CART_CALLS.set(0);
    }

    private MockHttpServletRequestBuilder agent(String path, String key, String body) {
        return post(path).header("Authorization", "Bearer " + KEY).header("API-Version", "2026-11-19")
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private int categories() {
        return jdbc.queryForObject("select count(*) from category where name like 'gw-%'", Integer.class);
    }

    private int receipts() {
        return jdbc.queryForObject("select count(*) from agent_idempotency_record", Integer.class);
    }

    // ------------------------------------------------------------------ headers

    @Test
    void missingOrWrongBearerIs401AndWrongVersionIs400() throws Exception {
        MvcResult none = mvc.perform(post("/carts").header("API-Version", "2026-11-19").header("Idempotency-Key", newKey())).andReturn();
        assertEquals(401, none.getResponse().getStatus());
        assertEquals("UNAUTHORIZED", body(none).get("code").asText());
        assertEquals("$.headers.Authorization", body(none).get("param").asText());

        MvcResult wrong = mvc.perform(post("/carts").header("Authorization", "Bearer " + KEY.replace('g', 'h'))
                .header("API-Version", "2026-11-19").header("Idempotency-Key", newKey())).andReturn();
        assertEquals(401, wrong.getResponse().getStatus());

        MvcResult version = mvc.perform(post("/carts").header("Authorization", "Bearer " + KEY).header("API-Version", "2025-01-01")
                .header("Idempotency-Key", newKey())).andReturn();
        assertEquals(400, version.getResponse().getStatus());
        assertEquals("$.headers.API-Version", body(version).get("param").asText());
        assertEquals("invalid_request", body(version).get("type").asText());
        assertEquals(0, CART_CALLS.get(), "a rejected request never reaches the controller");
    }

    @Test
    void everyPostNeedsAUuidV4KeyButGetDoesNot() throws Exception {
        for (String bad : new String[]{"", "not-a-uuid", "00000000-0000-1000-8000-000000000000"}) {
            MockHttpServletRequestBuilder b = post("/carts").header("Authorization", "Bearer " + KEY).header("API-Version", "2026-11-19");
            if (!bad.isEmpty()) b.header("Idempotency-Key", bad);
            MvcResult r = mvc.perform(b).andReturn();
            assertEquals(400, r.getResponse().getStatus(), "key [" + bad + "]");
            assertEquals("$.headers.Idempotency-Key", body(r).get("param").asText());
        }
        // a GET with valid Bearer and version passes the gateway: whatever it answers, it is not about the missing key
        MvcResult get = mvc.perform(get("/carts/none").header("Authorization", "Bearer " + KEY).header("API-Version", "2026-11-19")).andReturn();
        assertFalse(get.getResponse().getContentAsString().contains("Idempotency-Key"));
    }

    @Test
    void webEndpointsAreNotAskedForAgentHeaders() throws Exception {
        assertEquals(200, mvc.perform(get("/api/categories/tree")).andReturn().getResponse().getStatus());
    }

    @Test
    void theMerchantIdMustNotBeTheSecretKey() {
        assertThrows(IllegalStateException.class, () -> new AgentSecurityFilter("same-value", "same-value"));
        assertThrows(IllegalStateException.class, () -> new AgentSecurityFilter("k", " "));
        assertThrows(IllegalStateException.class, () -> new AgentSecurityFilter("k", "x".repeat(65)));
    }

    // ------------------------------------------------------------------ replay and conflict

    @Test
    void firstRequestIsStoredUnderThePublicMerchantIdNeverTheKey() throws Exception {
        String key = newKey();
        MvcResult first = mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        assertEquals(201, first.getResponse().getStatus());
        assertNull(first.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals("test-merchant", jdbc.queryForObject("select merchant_id from agent_idempotency_record", String.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from agent_idempotency_record where merchant_id = ?", Integer.class, KEY),
                "the merchant secret must never be written to the database");
        assertEquals(201, jdbc.queryForObject("select response_status from agent_idempotency_record", Integer.class));
    }

    @Test
    void sameKeyAndSameBodyReplaysTheFirstResponseWithoutRunningAgain() throws Exception {
        String key = newKey();
        mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        MvcResult replay = mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        assertEquals(201, replay.getResponse().getStatus());
        assertEquals("true", replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals("cart_1", body(replay).get("id").asText());
        assertEquals(1, CART_CALLS.get());
        assertEquals(1, categories());
        assertEquals(1, receipts());
    }

    @Test
    void theDigestIgnoresKeyOrderAndWhitespace() throws Exception {
        String key = newKey();
        mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1,\"b\":{\"x\":1,\"y\":2}}")).andReturn();
        MvcResult replay = mvc.perform(agent("/carts/_gateway-probe", key, "{ \"b\" : {\"y\":2, \"x\":1}, \"a\":1 }")).andReturn();
        assertEquals(201, replay.getResponse().getStatus());
        assertEquals("true", replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(1, CART_CALLS.get());
        // array order is meaningful: a different order is a different request
        String other = newKey();
        mvc.perform(agent("/carts/_gateway-probe", other, "{\"lines\":[1,2]}")).andReturn();
        MvcResult swapped = mvc.perform(agent("/carts/_gateway-probe", other, "{\"lines\":[2,1]}")).andReturn();
        assertEquals(400, swapped.getResponse().getStatus());
    }

    @Test
    void sameKeyWithADifferentBodyIsAnOrdinary400NotAnOrderConflict() throws Exception {
        String key = newKey();
        mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        MvcResult conflict = mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":2}")).andReturn();
        assertEquals(400, conflict.getResponse().getStatus());
        JsonNode error = body(conflict);
        assertEquals("invalid_request", error.get("type").asText());
        assertEquals("INVALID_PARAMS", error.get("code").asText());
        assertEquals("$.headers.Idempotency-Key", error.get("param").asText());
        assertFalse(error.has("order"));
        assertNull(conflict.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(1, CART_CALLS.get());
    }

    @Test
    void aRepeatedCompleteReturnsTheOriginalOrderWith409() throws Exception {
        String key = newKey();
        MvcResult first = mvc.perform(agent("/checkout_sessions/cs_1/complete", key, "{\"buyer\":{}}")).andReturn();
        assertEquals(200, first.getResponse().getStatus());
        MvcResult same = mvc.perform(agent("/checkout_sessions/cs_1/complete", key, "{\"buyer\":{}}")).andReturn();
        assertEquals(200, same.getResponse().getStatus());
        assertEquals("true", same.getResponse().getHeader("Idempotent-Replayed"));

        MvcResult conflict = mvc.perform(agent("/checkout_sessions/cs_1/complete", key, "{\"buyer\":{\"phone\":\"13800000000\"}}")).andReturn();
        assertEquals(409, conflict.getResponse().getStatus());
        assertEquals("true", conflict.getResponse().getHeader("Idempotent-Replayed"));
        JsonNode error = body(conflict);
        assertEquals("request_not_idempotent", error.get("type").asText());
        assertEquals("ORDER_ALREADY_EXISTS", error.get("code").asText());
        assertEquals("o-1", error.get("order").get("id").asText());
        assertEquals("cs_1", error.get("order").get("checkout_session_id").asText());
    }

    @Test
    void theScopeIncludesTheActualPath() throws Exception {
        String key = newKey();
        mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        MvcResult other = mvc.perform(agent("/checkout_sessions/cs_1/complete", key, "{\"a\":1}")).andReturn();
        assertEquals(200, other.getResponse().getStatus());
        assertNull(other.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(2, receipts());
    }

    @Test
    void pathsAreNormalizedForTheScope() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/checkout_sessions/cs_1/");
        assertEquals("/checkout_sessions/cs_1", AgentIdempotencyFilter.normalizedPath(request));
        request = new MockHttpServletRequest("POST", "/carts;jsessionid=abc");
        assertEquals("/carts", AgentIdempotencyFilter.normalizedPath(request));
        request = new MockHttpServletRequest("POST", "/carts");
        request.setContextPath("/shop");
        request.setRequestURI("/shop/carts");
        assertEquals("/carts", AgentIdempotencyFilter.normalizedPath(request));
    }

    // ------------------------------------------------------------------ failures are not cached and roll back

    @Test
    void aFailedRequestStoresNothingAndTheCorrectedRetryWithTheSameKeySucceeds() throws Exception {
        String key = newKey();
        MvcResult bad = mvc.perform(agent("/carts/_gateway-probe", key, "{\"bad\":true}")).andReturn();
        assertEquals(400, bad.getResponse().getStatus());
        assertEquals(0, receipts());

        MvcResult fixed = mvc.perform(agent("/carts/_gateway-probe", key, "{\"a\":1}")).andReturn();
        assertEquals(201, fixed.getResponse().getStatus());
        assertNull(fixed.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(1, receipts());
    }

    @Test
    void aBusinessErrorKeepsItsStatusAndUndoesTheWrites() throws Exception {
        MvcResult boom = mvc.perform(agent("/carts/boom", newKey(), "{}")).andReturn();
        assertEquals(409, boom.getResponse().getStatus(), "a handled business error must not turn into a 500");
        assertEquals(0, categories(), "the writes of a failed request are rolled back");
        assertEquals(0, receipts());
    }

    // ------------------------------------------------------------------ concurrency

    @Test
    void twoIdenticalFirstRequestsAtOnceBothSucceedAndOnlyOneWriteSurvives() throws Exception {
        String key = newKey();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<MvcResult>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                go.await();
                return mvc.perform(agent("/carts/_gateway-probe", key, "{\"race\":1}")).andReturn();
            }));
        }
        go.countDown();
        int replayed = 0;
        for (Future<MvcResult> f : results) {
            MvcResult r = f.get();
            assertEquals(201, r.getResponse().getStatus());
            assertEquals("cart_1", body(r).get("id").asText());
            if ("true".equals(r.getResponse().getHeader("Idempotent-Replayed"))) replayed++;
        }
        pool.shutdown();
        assertEquals(1, replayed, "exactly one of the two is answered from the other's receipt");
        assertEquals(1, receipts());
        assertEquals(1, categories(), "the loser's business write is rolled back");
        assertTrue(CART_CALLS.get() >= 1);
    }
}
