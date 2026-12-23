package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * AG-012 阶段 1～3 契约一致性回归：发现/Feed（阶段 1）、Cart（阶段 2）、Checkout（阶段 3）合并到同一候选版本后，
 * 错误对象与幂等重放头必须逐字段一致——四字段错误体 {type,code,message,param} 且 type 恒为 invalid_request，
 * 幂等重放统一携带 Idempotent-Replayed: true。全部走真实控制器与网关过滤链，不用 Mock 替换业务服务。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_stage13_contract;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=stage13-contract-key", "agent.merchant-id=stage13-merchant",
        "agent.public-base-url=https://shop.example.com/"})
@AutoConfigureMockMvc
class AgentStage1to3ContractConsistencyTest {
    private static final String KEY = "stage13-contract-key";

    @Autowired private MockMvc mvc;
    @Autowired private EntityManager em;
    @Autowired private TransactionTemplate tx;
    @Autowired private ObjectMapper json;

    private long productId;

    @BeforeEach
    void seed() {
        productId = tx.execute(s -> {
            Category category = new Category("stage13-" + UUID.randomUUID(), null);
            em.persist(category);
            Product p = Product.create("契约一致性-" + UUID.randomUUID(), "描述",
                    new BigDecimal("12.34"), new BigInteger("1000000"), category);
            em.persist(p);
            em.flush();
            return p.getId();
        });
    }

    @Test
    void errorBodyShapeIsUniformAcrossAllThreeStages() throws Exception {
        JsonNode feed = errorOf(get("/api/agent/feed"));                       // 阶段 1：未带商户凭据
        JsonNode cart = errorOf(authed(get("/carts/cart_missing_" + UUID.randomUUID()))); // 阶段 2
        JsonNode checkout = errorOf(authed(get("/checkout_sessions/cs_missing_" + UUID.randomUUID()))); // 阶段 3

        Set<String> expectedFields = Set.of("type", "code", "message", "param");
        for (JsonNode body : new JsonNode[]{feed, cart, checkout}) {
            assertEquals(expectedFields, fieldNames(body), "错误体字段集合必须逐字段一致");
            assertEquals("invalid_request", body.get("type").asText(), "type 必须统一为 invalid_request");
            assertTrue(body.has("code") && body.has("message") && body.has("param"));
            assertFalse(body.has("order"), "非幂等冲突错误不得携带 order");
        }
        assertEquals("UNAUTHORIZED", feed.get("code").asText());
        assertEquals("CART_NOT_FOUND", cart.get("code").asText());
        assertEquals("SESSION_NOT_FOUND", checkout.get("code").asText());
    }

    @Test
    void idempotentReplayHeaderIsUniformAcrossStages() throws Exception {
        String lines = "{\"line_items\":[{\"id\":\"" + productId + "\",\"quantity\":1}]}";

        MvcResult cart = postJson("/carts", lines, UUID.randomUUID().toString());
        assertEquals(201, cart.getResponse().getStatus());
        MvcResult cartReplay = postJson("/carts", lines, keyOf(cart));
        assertEquals(201, cartReplay.getResponse().getStatus());
        assertEquals("true", cartReplay.getResponse().getHeader("Idempotent-Replayed"));

        MvcResult checkout = postJson("/checkout_sessions", lines, UUID.randomUUID().toString());
        assertEquals(201, checkout.getResponse().getStatus());
        MvcResult checkoutReplay = postJson("/checkout_sessions", lines, keyOf(checkout));
        assertEquals(201, checkoutReplay.getResponse().getStatus());
        assertEquals("true", checkoutReplay.getResponse().getHeader("Idempotent-Replayed"));
    }

    private String keyOf(MvcResult r) {
        return r.getRequest().getHeader("Idempotency-Key");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder authed(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + KEY).header("API-Version", "2026-11-19");
    }

    private MvcResult postJson(String path, String body, String key) throws Exception {
        return mvc.perform(post(path)
                .header("Authorization", "Bearer " + KEY).header("API-Version", "2026-11-19")
                .header("Idempotency-Key", key)
                .contentType("application/json").content(body)).andReturn();
    }

    private JsonNode errorOf(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b) throws Exception {
        MvcResult r = mvc.perform(b).andReturn();
        assertTrue(r.getResponse().getStatus() >= 400, "期望非 2xx，实际 " + r.getResponse().getStatus());
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) names.add(it.next());
        return names;
    }
}
