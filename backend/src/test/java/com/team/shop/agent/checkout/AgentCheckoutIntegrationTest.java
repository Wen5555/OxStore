package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.AgentProtocolException;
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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_checkout_api;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=checkout-test-key",
        "agent.merchant-id=checkout-test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentCheckoutIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired AgentCheckoutService service;
    @Autowired CheckoutSessionRepository sessions;
    long first, second, custom, auction;

    @BeforeEach void seed() {
        long[] ids = tx.execute(s -> {
            Category category = new Category("co-" + UUID.randomUUID(), null);
            em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.50"), new BigInteger("999999999999999999"), category);
            Product b = Product.create("商品B", "描述", new BigDecimal("59.90"), 2, category);
            Product c = Product.create("定制", "描述", new BigDecimal("1.00"), 5, category);
            c.assignCatalog("SKU-" + UUID.randomUUID(), "SPU", java.util.Map.of(), true);
            Product d = Product.createAuction("拍卖", "描述", new BigDecimal("1.00"), category);
            em.persist(a); em.persist(b); em.persist(c); em.persist(d);
            em.flush();
            return new long[]{a.getId(), b.getId(), c.getId(), d.getId()};
        });
        first = ids[0]; second = ids[1]; custom = ids[2]; auction = ids[3];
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

    @Test void createReturnsAuthoritativeSnapshotWithoutStockChange() throws Exception {
        String stockA = db.queryForObject("select stock from product where id=?", String.class, first);
        String stockB = db.queryForObject("select stock from product where id=?", String.class, second);
        int sessionsBefore = count("agent_checkout_session");

        String request = "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":2},{\"id\":\"" + second + "\",\"quantity\":1}]}";
        var r = call("POST", "/checkout_sessions", request, UUID.randomUUID().toString());
        assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode created = body(r);
        assertEquals("in_progress", created.path("status").asText());
        assertEquals("CNY", created.path("currency").asText());
        assertEquals(String.valueOf(first), created.path("line_items").get(0).path("id").asText());
        assertEquals("商品A", created.path("line_items").get(0).path("name").asText());
        assertEquals(2, created.path("line_items").get(0).path("quantity").asInt());
        assertEquals(1250, created.path("line_items").get(0).path("unit_price").asInt());
        assertEquals(2500, created.path("line_items").get(0).path("line_total").asInt());
        assertEquals(5990, created.path("line_items").get(1).path("unit_price").asInt());
        assertEquals(5990, created.path("line_items").get(1).path("line_total").asInt());
        assertEquals("subtotal", created.path("totals").get(0).path("label").asText());
        assertEquals(8490, created.path("totals").get(0).path("amount").asInt());
        assertTrue(created.path("messages").isArray());
        String self = "https://shop.example.com/checkout_sessions/" + created.path("id").asText();
        assertEquals(json.readTree("[{\"rel\":\"self\",\"href\":\"" + self + "\"},"
                + "{\"rel\":\"complete\",\"href\":\"" + self + "/complete\"},"
                + "{\"rel\":\"continue\",\"href\":\"https://shop.example.com/agent/checkout/"
                + created.path("id").asText() + "\"}]"), created.path("links"));
        assertFalse(created.has("buyer"));

        assertEquals(stockA, db.queryForObject("select stock from product where id=?", String.class, first));
        assertEquals(stockB, db.queryForObject("select stock from product where id=?", String.class, second));
        assertEquals(sessionsBefore + 1, count("agent_checkout_session"));
        assertEquals(8490L, db.queryForObject("select total_cents from agent_checkout_session where public_id=?",
                Long.class, created.get("id").asText()));
        assertNull(db.queryForObject("select order_id from agent_checkout_session where public_id=?", Long.class,
                created.get("id").asText()));
    }

    @Test void updateReplacesLinesAndMergesBuyer() throws Exception {
        String id = create();
        MvcResult r1 = call("POST", "/checkout_sessions/" + id,
                "{\"buyer\":{\"phone\":\"13804801001\"},\"line_items\":[{\"id\":\"" + second + "\",\"quantity\":2}]}",
                UUID.randomUUID().toString());
        assertEquals(200, r1.getResponse().getStatus(), r1.getResponse().getContentAsString());
        assertEquals(11980, body(r1).path("totals").get(0).path("amount").asInt());

        MvcResult r2 = call("POST", "/checkout_sessions/" + id, lines(first, "2"), UUID.randomUUID().toString());
        assertEquals(200, r2.getResponse().getStatus(), r2.getResponse().getContentAsString());
        assertEquals(2500, body(r2).path("totals").get(0).path("amount").asInt());
        String buyer = db.queryForObject("select buyer_json from agent_checkout_session where public_id=?", String.class, id);
        assertTrue(buyer.contains("13804801001"), buyer);

        JsonNode latest = body(call("GET", "/checkout_sessions/" + id, null, null));
        assertEquals(String.valueOf(first), latest.path("line_items").get(0).path("id").asText());
        assertEquals(2500, latest.path("totals").get(0).path("amount").asInt());
    }

    @Test void badRequestsKeepSessionUnchanged() throws Exception {
        String id = create();
        JsonNode before = body(call("GET", "/checkout_sessions/" + id, null, null));
        for (String bad : List.of("{}", "{", "{\"line_items\":null}", "{\"line_items\":[]}",
                lines(first, "0"), lines(first, "-1"), lines(first, "1.5"), lines(first, "\"2\""),
                "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":1,\"text\":\"刻字\"}]}",
                "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":1},{\"id\":" + first + ",\"quantity\":2}]}",
                lines(first, "1").replace("}]}", "}],\"buyer\":{\"phone\":123}}"))) {
            MvcResult r = call("POST", "/checkout_sessions/" + id, bad, UUID.randomUUID().toString());
            assertEquals(400, r.getResponse().getStatus(), bad + " -> " + r.getResponse().getContentAsString());
            assertEquals(before, body(call("GET", "/checkout_sessions/" + id, null, null)));
        }
    }

    @Test void invalidProductsReturnProtocolErrorsAndKeepSession() throws Exception {
        String id = create();
        long none = Long.MAX_VALUE;
        for (Object[] tc : List.of(
                new Object[]{custom, 1, 400},
                new Object[]{auction, 1, 409},
                new Object[]{none, 1, 404},
                new Object[]{second, 3, 409})) {
            long product = (Long) tc[0]; int quantity = (Integer) tc[1]; int expected = (Integer) tc[2];
            String request = "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":1},{\"id\":\"" + product + "\",\"quantity\":" + quantity + "}]}";
            var r = call("POST", "/checkout_sessions/" + id, request, UUID.randomUUID().toString());
            assertEquals(expected, r.getResponse().getStatus(), request + " -> " + r.getResponse().getContentAsString());
            assertTrue(body(r).path("param").asText().startsWith("$.line_items[1]"));
            assertEquals(String.valueOf(first),
                    body(call("GET", "/checkout_sessions/" + id, null, null)).path("line_items").get(0).path("id").asText());
        }
    }

    @Test void missingSessionReturns404() throws Exception {
        assertEquals(404, call("GET", "/checkout_sessions/cs_nonexistent", null, null).getResponse().getStatus());
        var r = call("POST", "/checkout_sessions/cs_nonexistent", lines(first, "1"), UUID.randomUUID().toString());
        assertEquals(404, r.getResponse().getStatus());
        assertEquals("SESSION_NOT_FOUND", body(r).path("code").asText());
        assertEquals("checkout_session_id", body(r).path("param").asText());
    }

    @Test void terminalSessionUpdateReturns405() throws Exception {
        String id = create();
        tx.executeWithoutResult(s -> sessions.findByPublicId(id).orElseThrow().cancel(BusinessTime.now()));
        var r = call("POST", "/checkout_sessions/" + id, lines(first, "1"), UUID.randomUUID().toString());
        assertEquals(405, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("INVALID_PARAMS", body(r).path("code").asText());
        assertEquals("status", body(r).path("param").asText());
        // a finished session offers no way to complete it
        JsonNode links = body(call("GET", "/checkout_sessions/" + id, null, null)).path("links");
        assertEquals(2, links.size());
        assertEquals("self", links.get(0).path("rel").asText());
        assertEquals("continue", links.get(1).path("rel").asText());
    }

    private MvcResult preview(String id) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/checkout-previews/" + id)).andReturn();
    }

    @Test void publicPreviewShowsGoodsAndPricesButNothingAboutTheBuyer() throws Exception {
        String request = "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":2}],"
                + "\"buyer\":{\"id\":\"buyer-77\",\"name\":\"张同学\",\"email\":\"who@example.com\",\"phone\":\"13912345678\"}}";
        var created = call("POST", "/checkout_sessions", request, UUID.randomUUID().toString());
        String id = body(created).path("id").asText();
        int receipts = count("agent_idempotency_record");

        MvcResult r = preview(id);  // no token, no merchant key, no API-Version
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertTrue(r.getResponse().getHeader("Cache-Control").contains("no-store"));
        String text = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (String secret : List.of("buyer", "张同学", "who@example.com", "13912345678", "buyer-77", "links", "checkout-test-merchant")) {
            assertFalse(text.contains(secret), secret);
        }
        JsonNode data = body(r).path("data");
        assertEquals(json.readTree("{\"id\":\"" + id + "\",\"status\":\"in_progress\",\"currency\":\"CNY\","
                + "\"line_items\":[{\"id\":\"" + first + "\",\"name\":\"商品A\",\"quantity\":2,"
                + "\"unit_price\":1250,\"line_total\":2500}],\"totals\":[{\"label\":\"subtotal\",\"amount\":2500}]}"), data);
        assertEquals(receipts, count("agent_idempotency_record"));
    }

    @Test void previewFollowsTheStatusAndStaysReadOnly() throws Exception {
        String id = create();
        tx.executeWithoutResult(s -> sessions.findByPublicId(id).orElseThrow().cancel(BusinessTime.now()));
        assertEquals("canceled", body(preview(id)).path("data").path("status").asText());
        for (var write : List.of(post("/api/checkout-previews/" + id),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/checkout-previews/" + id),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/checkout-previews/" + id))) {
            assertNotEquals(200, mvc.perform(write).andReturn().getResponse().getStatus());
        }
        assertEquals("canceled", body(preview(id)).path("data").path("status").asText());
    }

    @Test void previewHidesUnknownAndOtherMerchantsSessions() throws Exception {
        assertEquals(404, preview("cs_nonexistent").getResponse().getStatus());
        String other = tx.execute(s -> sessions.save(com.team.shop.entity.CheckoutSession.open("cs_other_merchant",
                "another-merchant", "{}", "[{\"id\":\"1\"}]", 100)).getPublicId());
        MvcResult r = preview(other);
        assertEquals(404, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("SESSION_NOT_FOUND", body(r).path("code").asText());
    }

    @Test void aTotalBeyondSixtyFourBitsIsAProtocolError() throws Exception {
        int before = count("agent_checkout_session");
        var r = call("POST", "/checkout_sessions", lines(first, "999999999999999999"), UUID.randomUUID().toString());
        assertEquals(400, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("invalid_request", body(r).path("type").asText());
        assertEquals("INVALID_PARAMS", body(r).path("code").asText());
        assertEquals("$.line_items", body(r).path("param").asText());
        assertEquals(before, count("agent_checkout_session"));
    }

    @Test void identicalAndConflictingCreateReplays() throws Exception {
        String key = UUID.randomUUID().toString(), request = lines(first, "1");
        int before = count("agent_checkout_session");
        var initial = call("POST", "/checkout_sessions", request, key);
        var replay = call("POST", "/checkout_sessions", request, key);
        assertEquals(201, initial.getResponse().getStatus());
        assertEquals(body(initial), body(replay));
        assertEquals("true", replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(400, call("POST", "/checkout_sessions", lines(first, "2"), key).getResponse().getStatus());
        assertEquals(before + 1, count("agent_checkout_session"));
    }

    @Test void checkoutRoutesRequireMerchantAuthVersionAndPostIdempotency() throws Exception {
        assertEquals(401, mvc.perform(post("/checkout_sessions").contentType("application/json").content(lines(first, "1")))
                .andReturn().getResponse().getStatus());
        assertEquals(400, mvc.perform(post("/checkout_sessions").header("Authorization", "Bearer checkout-test-key")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json").content(lines(first, "1")))
                .andReturn().getResponse().getStatus());
        assertEquals(400, call("POST", "/checkout_sessions", lines(first, "1"), null).getResponse().getStatus());
    }

    @Test void merchantIsolation() throws Exception {
        String id = create();
        AgentProtocolException ex = assertThrows(AgentProtocolException.class, () -> service.get("another-merchant", id));
        assertEquals(404, ex.getStatus());
    }
}
