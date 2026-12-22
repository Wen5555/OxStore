package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** AG-026 / PB-AG06-AC2: importing a platform cart writes only the signed-in buyer's Web cart, all or nothing. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_cart_import;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=import-test-key",
        "agent.merchant-id=import-test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentCartImportIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    long first, second;

    @BeforeEach void seed() {
        long[] ids = tx.execute(s -> {
            Category category = new Category("import-" + UUID.randomUUID(), null);
            em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.34"), 10, category);
            Product b = Product.create("商品B", "描述", new BigDecimal("5.00"), 2, category);
            em.persist(a);
            em.persist(b);
            em.flush();
            return new long[]{a.getId(), b.getId()};
        });
        first = ids[0];
        second = ids[1];
    }

    private record Buyer(long id, String token) { }

    private Buyer buyer() throws Exception {
        String name = "imp" + UUID.randomUUID().toString().substring(0, 8);
        String phone = "13" + String.format("%09d", Math.floorMod(System.nanoTime(), 1_000_000_000L));
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("{\"username\":\"" + name + "\",\"password\":\"customer-pass-8\",\"phone\":\"" + phone + "\"}"));
        JsonNode login = body(mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("{\"username\":\"" + name + "\",\"password\":\"customer-pass-8\"}")).andReturn());
        return new Buyer(db.queryForObject("select id from customer where username=?", Long.class, name),
                login.path("data").path("token").asText());
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** A platform cart created through the real ACP endpoint: {productId, quantity, ...}. */
    private String platformCart(long... pairs) throws Exception {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            lines.append(i == 0 ? "" : ",").append("{\"id\":\"").append(pairs[i]).append("\",\"quantity\":").append(pairs[i + 1]).append('}');
        }
        MvcResult created = mvc.perform(post("/carts").header("Authorization", "Bearer import-test-key")
                .header("API-Version", "2026-11-19").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content("{\"line_items\":[" + lines + "]}")).andReturn();
        assertEquals(201, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        return body(created).path("id").asText();
    }

    private MvcResult doImport(Buyer buyer, String cartId, String key) throws Exception {
        var request = post("/api/cart-previews/" + cartId + "/import");
        if (buyer != null) request.header("Authorization", "Bearer " + buyer.token());
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn();
    }

    private Map<Long, String> webCart(Buyer buyer) {
        Map<Long, String> lines = new TreeMap<>();
        db.query("select product_id, quantity from cart_item where customer_id=?",
                row -> { lines.put(row.getLong(1), row.getString(2)); }, buyer.id());
        return lines;
    }

    private String platformState(String cartId) {
        return db.queryForList("select c.status, c.version, c.expires_at, i.product_id, i.quantity from agent_cart c "
                + "join agent_cart_item i on i.cart_id=c.id where c.public_id=? order by i.position", cartId).toString();
    }

    private String uuid() { return UUID.randomUUID().toString(); }

    @Test void importsOnlyIntoTheSignedInBuyersCartAndLeavesTheRestAlone() throws Exception {
        Buyer me = buyer(), other = buyer();
        String id = platformCart(first, 2, second, 1);
        String before = platformState(id);
        String stock = db.queryForList("select stock from product where id in (?,?) order by id", first, second).toString();
        int orders = db.queryForObject("select count(*) from shop_order", Integer.class);

        MvcResult result = doImport(me, id, uuid());

        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        assertEquals(2, body(result).path("data").path("items").size());
        assertEquals(Map.of(first, "2", second, "1"), webCart(me));
        assertTrue(webCart(other).isEmpty());
        assertEquals(before, platformState(id));
        assertEquals(stock, db.queryForList("select stock from product where id in (?,?) order by id", first, second).toString());
        assertEquals(orders, db.queryForObject("select count(*) from shop_order", Integer.class));
    }

    @Test void addsToWhatTheBuyerAlreadyHasAndRepeatingTheKeyAddsNothing() throws Exception {
        Buyer me = buyer();
        String id = platformCart(first, 2), key = uuid();
        assertEquals(200, doImport(me, id, key).getResponse().getStatus());
        JsonNode replay = body(doImport(me, id, key));
        assertEquals(0, replay.path("code").asInt());
        assertEquals(Map.of(first, "2"), webCart(me));

        assertEquals(200, doImport(me, id, uuid()).getResponse().getStatus());   // a new request adds again
        assertEquals(Map.of(first, "4"), webCart(me));

        // the replay still answers after the platform cancelled its cart
        db.update("update agent_cart set expires_at=? where public_id=?", BusinessTime.now().minusSeconds(1), id);
        assertEquals(200, doImport(me, id, key).getResponse().getStatus());
        assertEquals(Map.of(first, "4"), webCart(me));
    }

    @Test void oneUnavailableLineImportsNothingAndSaysWhy() throws Exception {
        Buyer me = buyer();
        String id = platformCart(first, 1, second, 2);
        String before = platformState(id);
        db.update("update product set stock='1' where id=?", second);

        MvcResult result = doImport(me, id, uuid());

        assertEquals(409, result.getResponse().getStatus());
        String message = body(result).path("message").asText();
        assertTrue(message.contains("商品B") && message.contains("库存不足"), message);
        assertFalse(message.contains("失败"), message);
        assertTrue(webCart(me).isEmpty());
        assertEquals(before, platformState(id));

        db.update("update product set stock='10', status='OFFLINE' where id=?", second);
        MvcResult offline = doImport(me, id, uuid());
        assertEquals(409, offline.getResponse().getStatus());
        assertTrue(body(offline).path("message").asText().contains("已下架"));
        assertTrue(webCart(me).isEmpty());
    }

    @Test void whatTheBuyerAlreadyHasCountsAgainstStockAndStaysUnchanged() throws Exception {
        Buyer me = buyer();
        String id = platformCart(second, 2);
        assertEquals(200, doImport(me, id, uuid()).getResponse().getStatus());
        MvcResult again = doImport(me, id, uuid());
        assertEquals(409, again.getResponse().getStatus());
        assertTrue(body(again).path("message").asText().contains("你的购物车已有 2"));
        assertEquals(Map.of(second, "2"), webCart(me));
    }

    @Test void anonymousSellerAndBadRequestsWriteNothing() throws Exception {
        Buyer me = buyer();
        String id = platformCart(first, 1);
        MvcResult anonymous = doImport(null, id, uuid());
        assertEquals(401, anonymous.getResponse().getStatus());
        assertEquals("请先登录", body(anonymous).path("message").asText());

        String seller = body(mvc.perform(post("/api/admin/auth/login").contentType("application/json")
                .content("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}")).andReturn()).path("data").path("token").asText();
        assertEquals(403, doImport(new Buyer(0, seller), id, uuid()).getResponse().getStatus());

        assertEquals(400, doImport(me, id, null).getResponse().getStatus());
        assertEquals(400, doImport(me, id, "not-a-uuid").getResponse().getStatus());
        assertTrue(webCart(me).isEmpty());
    }

    @Test void unknownCancelledExpiredAndEmptyCartsCannotBeImported() throws Exception {
        Buyer me = buyer();
        String cancelled = platformCart(first, 1);
        mvc.perform(post("/carts/" + cancelled + "/cancel").header("Authorization", "Bearer import-test-key")
                .header("API-Version", "2026-11-19").header("Idempotency-Key", uuid())).andReturn();
        String expired = platformCart(first, 1);
        db.update("update agent_cart set expires_at=? where public_id=?", BusinessTime.now().minusSeconds(1), expired);
        for (String id : List.of("cart_nobody_has_this", cancelled, expired)) {
            MvcResult result = doImport(me, id, uuid());
            assertEquals(404, result.getResponse().getStatus(), id);
            assertEquals("购物车不存在、已取消或已过期", body(result).path("message").asText());
        }

        String emptied = platformCart(first, 1);
        mvc.perform(put("/carts/" + emptied).header("Authorization", "Bearer import-test-key").header("API-Version", "2026-11-19")
                .contentType("application/json").content("{\"line_items\":[]}")).andReturn();
        assertEquals(400, doImport(me, emptied, uuid()).getResponse().getStatus());
        assertTrue(webCart(me).isEmpty());
    }

    @Test void theSameKeyForAnotherCartIsRefused() throws Exception {
        Buyer me = buyer();
        String a = platformCart(first, 1), b = platformCart(first, 1), key = uuid();
        assertEquals(200, doImport(me, a, key).getResponse().getStatus());
        MvcResult other = doImport(me, b, key);
        assertEquals(409, other.getResponse().getStatus());
        assertEquals(40916, body(other).path("code").asInt());
        assertEquals(Map.of(first, "1"), webCart(me));
    }

    @Test void concurrentClicksWithTheSameKeyAddOnce() throws Exception {
        Buyer me = buyer();
        String id = platformCart(first, 3), key = uuid();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<MvcResult>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) results.add(pool.submit(() -> { start.await(); return doImport(me, id, key); }));
            start.countDown();
            for (var future : results) assertEquals(200, future.get(30, TimeUnit.SECONDS).getResponse().getStatus());
            assertEquals(Map.of(first, "3"), webCart(me));
        } finally {
            pool.shutdownNow();
        }
    }
}
