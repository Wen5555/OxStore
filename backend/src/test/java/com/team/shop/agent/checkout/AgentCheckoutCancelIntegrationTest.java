package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.Category;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.Product;
import com.team.shop.repository.CheckoutSessionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AG-011 / PB-AG09-AC1: cancel an in-progress session; terminal sessions and missing sessions are refused.
 * Runs on H2; the gateway idempotency filter already replays a successful 200 cancel.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_checkout_cancel;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=checkout-test-key",
        "agent.merchant-id=checkout-test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentCheckoutCancelIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired CheckoutSessionRepository sessions;
    long first;

    @BeforeEach void seed() {
        db.execute("SET REFERENTIAL_INTEGRITY FALSE");
        for (String table : new String[]{"order_item", "shop_order", "agent_checkout_session",
                "agent_idempotency_record", "product", "category", "customer", "customer_phone_conflict",
                "phone_verification_code"}) {
            db.update("delete from " + table);
        }
        db.execute("SET REFERENTIAL_INTEGRITY TRUE");
        first = tx.execute(s -> {
            Category category = new Category("co-" + UUID.randomUUID(), null);
            em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.50"), new BigInteger("10"), category);
            em.persist(a);
            em.flush();
            return a.getId();
        });
    }

    private String lines(long id, String quantity) {
        return "{\"line_items\":[{\"id\":\"" + id + "\",\"quantity\":" + quantity + "}]}";
    }

    private MvcResult call(String method, String path, String body, String key) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .request(HttpMethod.valueOf(method), path)
                .header("Authorization", "Bearer checkout-test-key")
                .header("API-Version", "2026-11-19");
        if (key != null) request.header("Idempotency-Key", key);
        if (body != null) request.contentType("application/json").content(body);
        return mvc.perform(request).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String create() throws Exception {
        MvcResult r = call("POST", "/checkout_sessions", lines(first, "1"), UUID.randomUUID().toString());
        assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r).get("id").asText();
    }

    private int count(String table) { return db.queryForObject("select count(*) from " + table, Integer.class); }

    private String stock() { return db.queryForObject("select stock from product where id=?", String.class, first); }

    private String statusOf(String id) {
        return db.queryForObject("select status from agent_checkout_session where public_id=?", String.class, id);
    }

    @Test void cancelOfAnInProgressSessionReturns200CanceledWithoutStockOrOrder() throws Exception {
        String id = create();
        String stockBefore = stock();
        int ordersBefore = count("shop_order");

        MvcResult r = call("POST", "/checkout_sessions/" + id + "/cancel", null, UUID.randomUUID().toString());
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode out = body(r);
        assertEquals("canceled", out.path("status").asText());
        assertEquals("self", out.path("links").get(0).path("rel").asText());
        // a finished session keeps only itself and the read-only page (no way to complete it)
        assertEquals(2, out.path("links").size());
        assertEquals("continue", out.path("links").get(1).path("rel").asText());

        assertEquals("CANCELED", statusOf(id));
        assertNotNull(db.queryForObject("select canceled_at from agent_checkout_session where public_id=?",
                java.sql.Timestamp.class, id));
        assertEquals(ordersBefore, count("shop_order"));
        assertEquals(stockBefore, stock());
    }

    @Test void cancelOfAMissingSessionReturns404() throws Exception {
        MvcResult r = call("POST", "/checkout_sessions/cs_nonexistent/cancel", null, UUID.randomUUID().toString());
        assertEquals(404, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("invalid_request", body(r).path("type").asText());
        assertEquals("SESSION_NOT_FOUND", body(r).path("code").asText());
        assertEquals("checkout_session_id", body(r).path("param").asText());
    }

    @Test void cancelOfACompletedSessionReturns405AndChangesNothing() throws Exception {
        String id = create();
        // The complete endpoint is AG-010 (not merged yet): move the session to COMPLETED directly.
        tx.executeWithoutResult(s -> {
            CheckoutSession session = sessions.findByPublicId(id).orElseThrow();
            session.complete(999_999L, BusinessTime.now());
            sessions.saveAndFlush(session);
        });
        int ordersBefore = count("shop_order");
        String stockBefore = stock();

        MvcResult r = call("POST", "/checkout_sessions/" + id + "/cancel", null, UUID.randomUUID().toString());
        assertEquals(405, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("invalid_request", body(r).path("type").asText());
        assertEquals("SESSION_NOT_CANCELABLE", body(r).path("code").asText());
        assertEquals("status", body(r).path("param").asText());

        assertEquals("COMPLETED", statusOf(id));
        assertEquals(ordersBefore, count("shop_order"));
        assertEquals(stockBefore, stock());
    }

    @Test void cancelOfACanceledSessionReturns405() throws Exception {
        String id = create();
        assertEquals(200, call("POST", "/checkout_sessions/" + id + "/cancel", null,
                UUID.randomUUID().toString()).getResponse().getStatus());

        MvcResult r = call("POST", "/checkout_sessions/" + id + "/cancel", null, UUID.randomUUID().toString());
        assertEquals(405, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("SESSION_NOT_CANCELABLE", body(r).path("code").asText());
        assertEquals("CANCELED", statusOf(id));
    }

    @Test void anIdenticalCancelReplaysTheFirst200() throws Exception {
        String id = create();
        String key = UUID.randomUUID().toString();
        MvcResult firstCall = call("POST", "/checkout_sessions/" + id + "/cancel", null, key);
        assertEquals(200, firstCall.getResponse().getStatus(), firstCall.getResponse().getContentAsString());

        MvcResult replay = call("POST", "/checkout_sessions/" + id + "/cancel", null, key);
        assertEquals(200, replay.getResponse().getStatus());
        assertEquals("true", replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(body(firstCall), body(replay));
        assertEquals(1, count("agent_checkout_session"));
    }
}
