package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.Category;
import com.team.shop.entity.Customer;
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

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_checkout_complete;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=checkout-test-key",
        "agent.merchant-id=checkout-test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentCheckoutCompleteIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired CheckoutSessionRepository sessions;
    long first, second;
    long existingCustomer;

    @BeforeEach void seed() {
        db.execute("SET REFERENTIAL_INTEGRITY FALSE");
        for (String table : new String[]{"order_item", "shop_order", "agent_checkout_session",
                "agent_idempotency_record", "product", "category", "customer", "customer_phone_conflict",
                "phone_verification_code"}) {
            db.update("delete from " + table);
        }
        db.execute("SET REFERENTIAL_INTEGRITY TRUE");
        long[] ids = tx.execute(s -> {
            Category category = new Category("co-" + UUID.randomUUID(), null);
            em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.50"), new BigInteger("10"), category);
            Product b = Product.create("商品B", "描述", new BigDecimal("59.90"), 2, category);
            Customer existing = new Customer("buyer-existing", "dummy-hash", "13804801001", null, BusinessTime.now());
            em.persist(a); em.persist(b); em.persist(existing);
            em.flush();
            return new long[]{a.getId(), b.getId(), existing.getId()};
        });
        first = ids[0]; second = ids[1]; existingCustomer = ids[2];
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

    private String createSession(long product, int quantity) throws Exception {
        MvcResult r = call("POST", "/checkout_sessions", lines(product, String.valueOf(quantity)),
                UUID.randomUUID().toString());
        assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r).get("id").asText();
    }

    private int count(String table) { return db.queryForObject("select count(*) from " + table, Integer.class); }

    private String stock(long id) { return db.queryForObject("select stock from product where id=?", String.class, id); }

    private String statusOf(long id) {
        return db.queryForObject("select status from product where id=?", String.class, id);
    }

    private String complete(String id, String bodyText, String key) throws Exception {
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete", bodyText, key);
        return r.getResponse().getStatus() + "\n" + r.getResponse().getContentAsString(StandardCharsets.UTF_8)
                + "\nreplayed=" + r.getResponse().getHeader("Idempotent-Replayed");
    }

    // ------------------------------------------------------------------ ownership

    @Test void completeReusesTheExistingPhoneAndCreatesAContractAOrder() throws Exception {
        String id = create();
        int customersBefore = count("customer");
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode out = body(r);
        assertEquals("completed", out.path("status").asText());
        assertTrue(out.has("order"), out.toString());
        String sessionId = out.path("id").asText();
        String orderId = out.path("order").path("id").asText();
        assertEquals(sessionId, out.path("order").path("checkout_session_id").asText());
        assertFalse(orderId.isBlank());
        assertTrue(out.path("order").path("permalink_url").asText().startsWith("https://shop.example.com/me/orders/"));
        // the order belongs to the pre-existing account; no new customer row
        assertEquals(existingCustomer, db.queryForObject(
                "select customer_id from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", Long.class, sessionId));
        assertEquals(customersBefore, count("customer"));
        // a contract A order, pending payment, direct stock deduction
        assertEquals("A", db.queryForObject("select contract_version from shop_order where order_no=?", String.class, orderId));
        assertEquals("PENDING_PAYMENT", db.queryForObject("select status from shop_order where order_no=?", String.class, orderId));
        assertEquals("9", stock(first));
        assertEquals("COMPLETED", db.queryForObject(
                "select status from agent_checkout_session where public_id=?", String.class, sessionId));
    }

    @Test void completeAutoCreatesAnAccountForANewPhone() throws Exception {
        String id = create();
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804809001\"}}", UUID.randomUUID().toString());
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        String username = db.queryForObject("select username from customer where phone_normalized=?",
                String.class, "13804809001");
        assertEquals("13804809001", username);
        String hash = db.queryForObject("select password_hash from customer where phone_normalized=?",
                String.class, "13804809001");
        assertTrue(hash.startsWith("$2a$") || hash.startsWith("$2b$"), hash);
    }

    @Test void completeReusesTheSessionPhoneWhenTheBodyOmitsIt() throws Exception {
        // create a session carrying the phone, then complete with an empty body
        MvcResult created = call("POST", "/checkout_sessions",
                "{\"buyer\":{\"phone\":\"13804801001\"},\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":1}]}",
                UUID.randomUUID().toString());
        String id = body(created).path("id").asText();
        int customersBefore = count("customer");
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete", "{}", UUID.randomUUID().toString());
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals(existingCustomer, db.queryForObject(
                "select customer_id from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", Long.class, id));
        assertEquals(customersBefore, count("customer"));
    }

    @Test void completeWithoutAPhoneReturns400AndNeverCreatesAnOwnerlessOrder() throws Exception {
        String id = create();
        int ordersBefore = count("shop_order");
        String stockBefore = stock(first);
        for (String bodyText : new String[]{"{}", "{\"buyer\":{\"id\":\"plat-u1\",\"name\":\"张三\",\"email\":\"a@b.com\"}}"}) {
            MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete", bodyText, UUID.randomUUID().toString());
            assertEquals(400, r.getResponse().getStatus(), bodyText + " -> " + r.getResponse().getContentAsString());
            assertEquals("INVALID_PARAMS", body(r).path("code").asText());
            assertEquals("$.buyer.phone", body(r).path("param").asText());
        }
        assertEquals(ordersBefore, count("shop_order"));
        assertEquals(stockBefore, stock(first));
        assertEquals("IN_PROGRESS", db.queryForObject(
                "select status from agent_checkout_session where public_id=?", String.class, id));
    }

    // ------------------------------------------------------------------ address

    @Test void completeWithAnInvalidShippingAddressReturns400AndRollsBack() throws Exception {
        String id = create();
        int ordersBefore = count("shop_order");
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"},\"shipping_address\":{\"recipient\":\"张三\",\"phone\":\"13904802222\",\"address\":\" \"}}",
                UUID.randomUUID().toString());
        assertEquals(400, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("$.shipping_address", body(r).path("param").asText());
        assertEquals(ordersBefore, count("shop_order"));
        assertEquals("10", stock(first));
        assertEquals("IN_PROGRESS", db.queryForObject(
                "select status from agent_checkout_session where public_id=?", String.class, id));
    }

    @Test void completeWithAValidShippingAddressSnapshotsIt() throws Exception {
        String id = create();
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"},\"shipping_address\":{\"recipient\":\"张三\",\"phone\":\"13904802222\",\"address\":\"示例市示例路 1 号\"}}",
                UUID.randomUUID().toString());
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("张三", db.queryForObject(
                "select delivery_recipient from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", String.class, id));
        assertEquals("13904802222", db.queryForObject(
                "select delivery_phone from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", String.class, id));
    }

    // ------------------------------------------------------------------ stock / price

    @Test void aShortSecondLineRollsTheWholeOrderBackAndRetryAfterUpdateSucceeds() throws Exception {
        MvcResult created = call("POST", "/checkout_sessions",
                "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":2},{\"id\":\"" + second + "\",\"quantity\":2}]}",
                UUID.randomUUID().toString());
        assertEquals(201, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        String id = json.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("id").asText();
        db.update("update product set stock=? where id=?", "1", second);

        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(409, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("STOCK_NOT_ENOUGH", body(r).path("code").asText());
        assertEquals("$.line_items[1].quantity", body(r).path("param").asText());
        assertTrue(body(r).path("message").asText().contains(String.valueOf(second)), body(r).toString());
        // no partial deduction, no order, session still in progress
        assertEquals("10", stock(first));
        assertEquals("1", stock(second));
        assertEquals(0, db.queryForObject(
                "select count(*) from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", Integer.class, id));
        assertEquals("IN_PROGRESS", db.queryForObject(
                "select status from agent_checkout_session where public_id=?", String.class, id));

        // fix the quantity and retry with a new key
        MvcResult update = call("POST", "/checkout_sessions/" + id,
                "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":2},{\"id\":\"" + second + "\",\"quantity\":1}]}",
                UUID.randomUUID().toString());
        assertEquals(200, update.getResponse().getStatus(), update.getResponse().getContentAsString());
        MvcResult retry = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(200, retry.getResponse().getStatus(), retry.getResponse().getContentAsString());
        assertEquals("8", stock(first));
        assertEquals("0", stock(second));
        assertEquals("AUTO_ZERO", db.queryForObject(
                "select offline_reason from product where id=?", String.class, second));
    }

    @Test void aPriceChangeRejectsTheWholeOrderUntilTheSessionIsRefreshed() throws Exception {
        String id = create();
        db.update("update product set price=? where id=?", new BigDecimal("18.80"), first);
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(409, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("INVALID_PARAMS", body(r).path("code").asText());
        assertEquals("$.line_items[0].unit_price", body(r).path("param").asText());
        assertEquals("10", stock(first));
        assertEquals(0, count("shop_order"));

        // refresh the snapshot (now 1880 cents) and complete again
        MvcResult update = call("POST", "/checkout_sessions/" + id, lines(first, "1"), UUID.randomUUID().toString());
        assertEquals(200, update.getResponse().getStatus(), update.getResponse().getContentAsString());
        MvcResult retry = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(200, retry.getResponse().getStatus(), retry.getResponse().getContentAsString());
        String orderId = body(retry).path("order").path("id").asText();
        assertEquals(new BigDecimal("18.80"), db.queryForObject(
                "select unit_price_snapshot from order_item where order_id = "
                        + "(select id from shop_order where order_no=?)", BigDecimal.class, orderId));
    }

    // ------------------------------------------------------------------ idempotency & terminal

    @Test void completedSessionReplaysAndConflictsReturnTheOriginalOrder() throws Exception {
        String id = create();
        String request = "{\"buyer\":{\"phone\":\"13804801001\"}}";
        String key = UUID.randomUUID().toString();
        MvcResult firstCall = call("POST", "/checkout_sessions/" + id + "/complete", request, key);
        assertEquals(200, firstCall.getResponse().getStatus(), firstCall.getResponse().getContentAsString());
        JsonNode order = body(firstCall).path("order");
        assertFalse(order.isMissingNode());

        MvcResult replay = call("POST", "/checkout_sessions/" + id + "/complete", request, key);
        assertEquals(200, replay.getResponse().getStatus());
        assertEquals("true", replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(order, body(replay).path("order"));

        MvcResult conflict = call("POST", "/checkout_sessions/" + id + "/complete", request, UUID.randomUUID().toString());
        assertEquals(409, conflict.getResponse().getStatus(), conflict.getResponse().getContentAsString());
        assertEquals("true", conflict.getResponse().getHeader("Idempotent-Replayed"));
        JsonNode error = body(conflict);
        assertEquals("request_not_idempotent", error.path("type").asText());
        assertEquals("ORDER_ALREADY_EXISTS", error.path("code").asText());
        assertEquals(order, error.path("order"));
        // exactly one order, no double stock deduction
        assertEquals(1, db.queryForObject(
                "select count(*) from shop_order where checkout_session_id = "
                        + "(select id from agent_checkout_session where public_id=?)", Integer.class, id));
        assertEquals("9", stock(this.first));
    }

    @Test void tenIdenticalCompletesAtOnceAllGetTheOneOrder() throws Exception {
        String id = create();
        String key = UUID.randomUUID().toString();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(10);
        var start = new java.util.concurrent.CountDownLatch(1);
        var calls = new java.util.ArrayList<java.util.concurrent.Future<MvcResult>>();
        try {
            for (int i = 0; i < 10; i++) {
                calls.add(pool.submit(() -> {
                    start.await();
                    return call("POST", "/checkout_sessions/" + id + "/complete",
                            "{\"buyer\":{\"phone\":\"13804801001\"}}", key);
                }));
            }
            start.countDown();
            var orders = new java.util.HashSet<JsonNode>();
            int replayed = 0;
            for (var future : calls) {
                MvcResult r = future.get(60, java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
                orders.add(body(r).path("order"));
                if ("true".equals(r.getResponse().getHeader("Idempotent-Replayed"))) replayed++;
            }
            assertEquals(1, orders.size());
            assertEquals(9, replayed);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, count("shop_order"));
        assertEquals("9", stock(first));
    }

    @Test void completeOfACanceledSessionReturns405() throws Exception {
        String id = create();
        tx.executeWithoutResult(s -> sessions.findByPublicId(id).orElseThrow().cancel(BusinessTime.now()));
        MvcResult r = call("POST", "/checkout_sessions/" + id + "/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(405, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("INVALID_PARAMS", body(r).path("code").asText());
        assertEquals("status", body(r).path("param").asText());
        assertEquals("10", stock(first));
        assertEquals(0, count("shop_order"));
    }

    @Test void completeOfAMissingSessionReturns404() throws Exception {
        MvcResult r = call("POST", "/checkout_sessions/cs_nonexistent/complete",
                "{\"buyer\":{\"phone\":\"13804801001\"}}", UUID.randomUUID().toString());
        assertEquals(404, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        assertEquals("SESSION_NOT_FOUND", body(r).path("code").asText());
        assertEquals("checkout_session_id", body(r).path("param").asText());
    }
}
