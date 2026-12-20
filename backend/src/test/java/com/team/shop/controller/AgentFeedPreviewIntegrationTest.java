package com.team.shop.controller;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AG-025: the buyer page reads the Feed through a public Web endpoint, so the browser never needs the merchant key.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_feed_preview_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-api-key=preview-test-key", "agent.merchant-id=test-merchant",
        "agent.public-base-url=https://shop.example.com/"})
@AutoConfigureMockMvc
class AgentFeedPreviewIntegrationTest {
    private static final String PREVIEW = "/api/products/agent-feed";

    @Autowired private MockMvc mvc;
    @Autowired private EntityManager em;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @BeforeEach
    void seed() {
        jdbc.update("delete from product_image");
        jdbc.update("delete from product");
        jdbc.update("delete from category");
        tx.executeWithoutResult(s -> {
            Category root = new Category("数码", null);
            em.persist(root);
            Category leaf = new Category("手机", root);
            em.persist(leaf);
            Product phone = Product.create("红色手机", "好用", new BigDecimal("1999.00"), BigInteger.valueOf(5), leaf);
            phone.assignCatalog("PHONE-RED", "PHONE", Map.of("color", "红"), false);
            em.persist(phone);
            Product cup = Product.create("刻字杯", "可刻字", new BigDecimal("39.90"),
                    new BigInteger("123456789012345678901234567890"), leaf);
            cup.assignCatalog("CUP-ENGRAVE", "CUP", Map.of(), true);
            em.persist(cup);
            em.persist(Product.create("售罄", "x", new BigDecimal("1.00"), BigInteger.ZERO, leaf));
        });
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void worksWithoutAnyCredentialAndCarriesNoKey() throws Exception {
        MvcResult r = mvc.perform(get(PREVIEW)).andExpect(status().isOk()).andReturn();
        String body = text(r);
        assertFalse(body.contains("preview-test-key"), "the merchant key must never appear in the body");
        assertTrue(r.getResponse().getHeaderNames().stream().noneMatch(h -> h.equalsIgnoreCase("Authorization")));

        JsonNode root = json.readTree(body);
        assertEquals(2, root.get("total").asInt(), "sold-out products are not listed");
        assertEquals(1, root.get("page").asInt());
        assertEquals(50, root.get("size").asInt());
        JsonNode first = root.get("products").get(0);
        for (String field : new String[]{"id", "sku", "name", "price", "stock", "category", "description", "images",
                "attributes", "created_at", "updated_at"}) {
            assertTrue(first.has(field), "missing Feed field " + field);
        }
    }

    @Test
    void bodyIsIdenticalToTheKeyedAgentFeed() throws Exception {
        String preview = text(mvc.perform(get(PREVIEW)).andExpect(status().isOk()).andReturn());
        String agent = text(mvc.perform(get("/api/agent/feed")
                        .header("Authorization", "Bearer preview-test-key").header("API-Version", "2026-11-19"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(json.readTree(agent), json.readTree(preview));
    }

    @Test
    void agentFeedItselfStillRequiresTheKey() throws Exception {
        mvc.perform(get("/api/agent/feed")).andExpect(status().isUnauthorized());
    }

    @Test
    void paginatesAndKeepsHugeStockExact() throws Exception {
        JsonNode second = json.readTree(text(mvc.perform(get(PREVIEW).param("page", "2").param("size", "1"))
                .andExpect(status().isOk()).andReturn()));
        assertEquals(2, second.get("total").asInt());
        assertEquals(1, second.get("products").size());
        assertEquals(2, second.get("page").asInt());
        JsonNode all = json.readTree(text(mvc.perform(get(PREVIEW)).andReturn()));
        boolean exact = false;
        for (JsonNode p : all.get("products")) {
            if ("CUP-ENGRAVE".equals(p.get("sku").asText())) {
                exact = "123456789012345678901234567890".equals(p.get("stock").asText());
            }
        }
        assertTrue(exact, "stock keeps its full precision on the wire");
    }

    @Test
    void badParametersAreRejectedInWebFormat() throws Exception {
        for (String[] bad : new String[][]{{"page", "0"}, {"page", "-1"}, {"size", "0"}, {"size", "101"},
                {"page", "abc"}, {"size", "x"}}) {
            mvc.perform(get(PREVIEW).param(bad[0], bad[1])).andExpect(status().isBadRequest());
        }
    }

    @Test
    void isReadOnly() throws Exception {
        int code = mvc.perform(post(PREVIEW)).andReturn().getResponse().getStatus();
        assertTrue(code == 405 || code == 401 || code == 403, "POST must not be accepted, got " + code);
    }
}
