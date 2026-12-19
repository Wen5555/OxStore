package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.controller.agent.AgentDiscoveryController;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * AG-002 发现文档与 AG-006 商品 Feed：协议字段名、过滤、分页、容错和阶段开关（H2 + MockMvc，经过 Agent 网关）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_feed_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=feed-test-key", "agent.merchant-id=test-merchant",
        "agent.public-base-url=https://shop.example.com/"})
@AutoConfigureMockMvc
class AgentFeedDiscoveryIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private EntityManager em;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    private Long phoneId;
    private Long cupId;
    private Long brokenId;

    @BeforeEach
    void seed() {
        jdbc.update("delete from product_image");
        jdbc.update("delete from product");
        jdbc.update("delete from category");
        Long[] ids = tx.execute(s -> {
            Category root = new Category("数码", null);
            em.persist(root);
            Category leaf = new Category("手机", root);
            em.persist(leaf);
            Product phone = Product.create("红色手机", "<p>很<b>好</b>用</p><script>alert(1)</script>", new BigDecimal("1999.00"),
                    BigInteger.valueOf(5), leaf);
            phone.assignCatalog("PHONE-RED", "PHONE", Map.of("color", "红"), false);
            phone.addImage("/api/images/a.png", 0, "image/png", 10);
            phone.addImage("/api/images/b.png", 1, "image/png", 10);
            em.persist(phone);
            Product cup = Product.create("刻字杯", "可刻字", new BigDecimal("39.90"), new BigInteger("123456789012345678901234567890"), leaf);
            cup.assignCatalog("CUP-ENGRAVE", "CUP", Map.of(), true);
            em.persist(cup);
            em.persist(Product.create("售罄", "x", new BigDecimal("1.00"), BigInteger.ZERO, leaf));
            em.persist(Product.createAuction("拍卖品", "x", new BigDecimal("10.00"), leaf));
            Product offline = Product.create("下架", "x", new BigDecimal("2.00"), BigInteger.TEN, leaf);
            offline.takeOffline(BusinessTime.now());
            em.persist(offline);
            Product broken = Product.create("坏属性", "x", new BigDecimal("2.00"), BigInteger.TEN, leaf);
            broken.assignCatalog("BROKEN", "BROKEN", Map.of(), false);
            em.persist(broken);
            em.flush();
            return new Long[]{phone.getId(), cup.getId(), broken.getId()};
        });
        phoneId = ids[0];
        cupId = ids[1];
        brokenId = ids[2];
        jdbc.update("update product set published_at = ?, updated_at = ? where id = ?",
                LocalDateTime.of(2026, 12, 1, 8, 30, 0), LocalDateTime.of(2026, 12, 19, 10, 0, 0), phoneId);
    }

    /** The body as UTF-8: the response declares no charset, and MockMvc would otherwise read it as ISO-8859-1. */
    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult call(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer feed-test-key").header("API-Version", "2026-11-19")).andReturn();
    }

    private JsonNode feed(String query) throws Exception {
        MvcResult r = call("/api/agent/feed" + query);
        assertEquals(200, r.getResponse().getStatus(), text(r));
        return json.readTree(text(r));
    }

    // ------------------------------------------------------------------ Feed content

    @Test
    void feedListsOnlyOnlineFixedPriceProductsInStockOrderedById() throws Exception {
        JsonNode body = feed("");
        assertEquals(3, body.get("total").asInt());
        assertEquals(1, body.get("page").asInt());
        assertEquals(50, body.get("size").asInt());
        JsonNode products = body.get("products");
        assertEquals(List.of(String.valueOf(phoneId), String.valueOf(cupId), String.valueOf(brokenId)),
                List.of(products.get(0).get("id").asText(), products.get(1).get("id").asText(), products.get(2).get("id").asText()),
                "sold-out, auction and offline products are excluded; custom products are included");
    }

    @Test
    void productFieldsFollowTheProtocolNamesAndFormats() throws Exception {
        JsonNode phone = feed("").get("products").get(0);
        assertTrue(phone.get("id").isTextual(), "ids are strings");
        assertEquals("PHONE-RED", phone.get("sku").asText());
        assertEquals(199900, phone.get("price").asLong(), "price is CNY in integer cents");
        assertEquals(5, phone.get("stock").asInt());
        assertEquals("手机", phone.get("category").asText());
        assertEquals("很好用", phone.get("description").asText(), "HTML and scripts are removed");
        assertEquals("红", phone.get("attributes").get("color").asText());
        assertEquals("2026-12-01T00:30:00Z", phone.get("created_at").asText(), "Shanghai 08:30 is 00:30 UTC");
        assertEquals("2026-12-19T02:00:00Z", phone.get("updated_at").asText());
        assertEquals(List.of("https://shop.example.com/api/images/a.png", "https://shop.example.com/api/images/b.png"),
                List.of(phone.get("images").get(0).asText(), phone.get("images").get(1).asText()));
        for (String camel : new String[]{"updatedAt", "createdAt", "requiresCustomization", "sellingMode"}) {
            assertFalse(phone.has(camel), "no Web-style field " + camel);
        }
        Iterator<String> names = phone.fieldNames();
        int count = 0;
        while (names.hasNext()) {
            names.next();
            count++;
        }
        assertEquals(11, count, "exactly the protocol fields");
    }

    @Test
    void customProductsAreListedWithTheWebOrderHintAndEmptyOptionalsAreNotNull() throws Exception {
        JsonNode cup = feed("").get("products").get(1);
        assertEquals("可刻字 需回 Web 端下单", cup.get("description").asText());
        assertTrue(cup.get("images").isArray() && cup.get("images").isEmpty());
        assertTrue(cup.get("attributes").isObject() && cup.get("attributes").isEmpty());
        assertEquals("123456789012345678901234567890", cup.get("stock").asText(), "stock keeps its full precision");
        assertEquals(3990, cup.get("price").asLong());
    }

    @Test
    void oneProductWithUnreadableAttributesDoesNotBreakThePage() throws Exception {
        jdbc.update("update product set attributes_json = '{\"a\":{\"b\":1}}' where id = ?", brokenId);
        JsonNode body = feed("");
        assertEquals(3, body.get("products").size());
        JsonNode broken = body.get("products").get(2);
        assertEquals("BROKEN", broken.get("sku").asText());
        assertTrue(broken.get("attributes").isObject() && broken.get("attributes").isEmpty());
    }

    @Test
    void timestampsDoNotDependOnTheJvmTimeZone() {
        TimeZone original = TimeZone.getDefault();
        try {
            for (String zone : new String[]{"UTC", "Asia/Shanghai", "America/Los_Angeles"}) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                assertEquals("2026-12-19T02:00:00Z", BusinessTime.toIsoUtc(LocalDateTime.of(2026, 12, 19, 10, 0, 0)), zone);
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    // ------------------------------------------------------------------ pagination

    @Test
    void paginationSplitsTheCatalogAndAPageBeyondTheEndIsEmptyWithTheRealTotal() throws Exception {
        JsonNode first = feed("?page=1&size=2");
        assertEquals(2, first.get("products").size());
        assertEquals(3, first.get("total").asInt());
        JsonNode second = feed("?page=2&size=2");
        assertEquals(1, second.get("products").size());
        assertEquals("BROKEN", second.get("products").get(0).get("sku").asText());
        for (String beyond : new String[]{"?page=999999", "?page=2147483647&size=100"}) {
            JsonNode empty = feed(beyond);
            assertTrue(empty.get("products").isEmpty(), beyond);
            assertEquals(3, empty.get("total").asInt(), beyond);
        }
    }

    @Test
    void invalidPaginationIsAnAgentErrorForPageOrSize() throws Exception {
        String[][] cases = {{"?page=abc", "page"}, {"?page=0", "page"}, {"?page=-1", "page"}, {"?page=1.5", "page"},
                {"?size=abc", "size"}, {"?size=0", "size"}, {"?size=101", "size"}, {"?size=-5", "size"},
                {"?size=99999999999", "size"}};
        for (String[] c : cases) {
            MvcResult r = call("/api/agent/feed" + c[0]);
            assertEquals(400, r.getResponse().getStatus(), c[0]);
            JsonNode error = json.readTree(text(r));
            assertEquals("invalid_request", error.get("type").asText(), c[0]);
            assertEquals("INVALID_PARAMS", error.get("code").asText(), c[0]);
            assertEquals(c[1], error.get("param").asText(), c[0]);
        }
        assertEquals(100, feed("?size=100").get("size").asInt(), "100 is the maximum");
    }

    @Test
    void theFeedNeedsTheMerchantCredentials() throws Exception {
        MvcResult none = mvc.perform(get("/api/agent/feed")).andReturn();
        assertEquals(401, none.getResponse().getStatus());
        MvcResult version = mvc.perform(get("/api/agent/feed").header("Authorization", "Bearer feed-test-key")).andReturn();
        assertEquals(400, version.getResponse().getStatus());
    }

    // ------------------------------------------------------------------ discovery

    @Test
    void discoveryAtStageOneAnnouncesOnlyTheFeed() throws Exception {
        MvcResult r = call("/.well-known/acp.json");
        assertEquals(200, r.getResponse().getStatus());
        JsonNode doc = json.readTree(text(r));
        assertEquals("acp", doc.get("protocol").get("name").asText());
        assertEquals("2026-11-19", doc.get("protocol").get("supported_versions").get(0).asText());
        assertEquals("rest", doc.get("transports").get(0).asText());
        assertEquals(1, doc.get("capabilities").get("services").size());
        assertEquals("product_feed", doc.get("capabilities").get("services").get(0).asText());
        assertEquals("https://shop.example.com/api/agent/feed", doc.get("endpoints").get("product_feed").asText());
        assertEquals("", doc.get("endpoints").get("carts").asText(), "a stage that is not open is left blank");
        assertEquals("", doc.get("endpoints").get("checkout_sessions").asText());
        assertEquals(401, mvc.perform(get("/.well-known/acp.json")).andReturn().getResponse().getStatus());
    }

    @Test
    void discoveryOpensEndpointsStageByStage() {
        String base = "https://shop.example.com/";
        assertEquals(List.of("product_feed"), services(base, 1));
        assertEquals(List.of("product_feed", "carts"), services(base, 2));
        assertEquals(List.of("product_feed", "carts", "checkout"), services(base, 3));
        assertEquals(List.of("product_feed", "carts", "checkout", "merchant_agent"), services(base, 4));
        assertEquals(List.of("product_feed"), services(base, 0), "below 1 is clamped to stage 1");
        assertEquals(4, services(base, 9).size(), "above 4 is clamped to stage 4");

        @SuppressWarnings("unchecked")
        Map<String, String> endpoints = (Map<String, String>) new AgentDiscoveryController(base, 3).discover().get("endpoints");
        assertEquals("https://shop.example.com/carts", endpoints.get("carts"));
        assertEquals("https://shop.example.com/checkout_sessions", endpoints.get("checkout_sessions"));
        assertEquals("", endpoints.get("merchant_agent"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> services(String base, int stage) {
        Map<String, Object> doc = new AgentDiscoveryController(base, stage).discover();
        return (List<String>) ((Map<String, Object>) doc.get("capabilities")).get("services");
    }
}
