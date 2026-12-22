package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.cart.AgentCartService;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** AG-027: the seller console drives Agent carts with the seller's own JWT; the merchant key stays on the server. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin_agent_cart;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=console-test-key-9a1f",
        "agent.merchant-id=console-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AdminAgentCartIntegrationTest {
    private static final String BASE = "/api/admin/agent/carts";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired AgentCartService service;
    private long first, second;
    private String seller;

    @BeforeEach void seed() throws Exception {
        long[] ids = tx.execute(s -> {
            Category category = new Category("console-" + UUID.randomUUID(), null);
            em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.34"), new BigInteger("999999999999999999999999999999"), category);
            Product b = Product.create("商品B", "描述", new BigDecimal("5.00"), 2, category);
            em.persist(a);
            em.persist(b);
            em.flush();
            return new long[]{a.getId(), b.getId()};
        });
        first = ids[0];
        second = ids[1];
        seller = token("/api/admin/auth/login", "admin", "Test-Pass-9931!");
    }

    private String token(String path, String username, String password) throws Exception {
        MvcResult login = mvc.perform(post(path).contentType("application/json")
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")).andReturn();
        return body(login).path("data").path("token").asText();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult call(String method, String path, String content, String token) throws Exception {
        var request = request(org.springframework.http.HttpMethod.valueOf(method), path);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (content != null) request.contentType("application/json").content(content);
        return mvc.perform(request).andReturn();
    }

    private String lines(long id, String quantity) {
        return "{\"line_items\":[{\"id\":\"" + id + "\",\"quantity\":" + quantity + "}]}";
    }

    @Test void theSellerRunsTheWholeCartLifecycleWithoutTheMerchantKey() throws Exception {
        String stock = db.queryForObject("select stock from product where id=?", String.class, second);
        int orders = db.queryForObject("select count(*) from shop_order", Integer.class);

        MvcResult created = call("POST", BASE, lines(first, "2"), seller);
        assertEquals(200, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        JsonNode cart = body(created).path("data");
        String id = cart.path("id").asText();
        assertEquals(2468, cart.path("totals").get(1).path("amount").asInt());
        assertEquals("https://shop.example.com/cart/" + id, cart.path("continue_url").asText());

        JsonNode replaced = body(call("PUT", BASE + "/" + id, lines(second, "1"), seller)).path("data");
        assertEquals(String.valueOf(second), replaced.path("line_items").get(0).path("item").path("id").asText());
        assertEquals(500, body(call("GET", BASE + "/" + id, null, seller)).path("data").path("totals").get(1).path("amount").asInt());
        assertTrue(body(call("PUT", BASE + "/" + id, "{\"line_items\":[]}", seller)).path("data").path("line_items").isEmpty());

        assertEquals(200, call("POST", BASE + "/" + id + "/cancel", null, seller).getResponse().getStatus());
        MvcResult gone = call("GET", BASE + "/" + id, null, seller);
        assertEquals(404, gone.getResponse().getStatus());
        assertEquals("CART_NOT_FOUND", body(gone).path("data").path("errorCode").asText());

        assertEquals(stock, db.queryForObject("select stock from product where id=?", String.class, second));
        assertEquals(orders, db.queryForObject("select count(*) from shop_order", Integer.class));
    }

    @Test void onlyASellerMayUseItAndNothingSecretComesBack() throws Exception {
        assertEquals(401, call("POST", BASE, lines(first, "1"), null).getResponse().getStatus());
        assertEquals(401, call("POST", BASE, lines(first, "1"), "console-test-key-9a1f").getResponse().getStatus());
        String name = "cons" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("{\"username\":\"" + name + "\",\"password\":\"customer-pass-8\",\"phone\":\"13900000077\"}"));
        String buyer = token("/api/auth/login", name, "customer-pass-8");
        assertEquals(403, call("POST", BASE, lines(first, "1"), buyer).getResponse().getStatus());
        MvcResult created = call("POST", BASE, lines(first, "1"), seller);
        assertFalse(created.getResponse().getContentAsString().contains("console-test-key-9a1f"));
    }

    @Test void thePlatformsBuyerDetailsAreNeverShownAndSurviveASellerEdit() throws Exception {
        String buyerBlock = "{\"name\":\"PRIVATE-NAME\",\"phone\":\"13812345678\"}";
        String id = service.create("console-merchant",
                json.readTree("{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":1}],\"buyer\":" + buyerBlock + "}")).path("id").asText();

        for (MvcResult result : new MvcResult[]{
                call("GET", BASE + "/" + id, null, seller),
                call("PUT", BASE + "/" + id, "{\"line_items\":[{\"id\":\"" + first + "\",\"quantity\":2}],\"buyer\":{\"name\":\"SELLER\"}}", seller)}) {
            assertEquals(200, result.getResponse().getStatus());
            assertFalse(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("PRIVATE-NAME"));
            assertFalse(body(result).path("data").has("buyer"));
        }
        assertEquals(buyerBlock, db.queryForObject("select buyer_json from agent_cart where public_id=?", String.class, id));
    }

    @Test void anotherMerchantsCartIsInvisible() throws Exception {
        String id = service.create("some-other-merchant", json.readTree(lines(first, "1"))).path("id").asText();
        assertEquals(404, call("GET", BASE + "/" + id, null, seller).getResponse().getStatus());
        assertEquals(404, call("POST", BASE + "/" + id + "/cancel", null, seller).getResponse().getStatus());
    }

    @Test void refusalsKeepTheCartAndSayWhichLine() throws Exception {
        String id = body(call("POST", BASE, lines(first, "1"), seller)).path("data").path("id").asText();
        MvcResult tooMany = call("PUT", BASE + "/" + id, lines(second, "3"), seller);
        assertEquals(409, tooMany.getResponse().getStatus());
        assertEquals("STOCK_NOT_ENOUGH", body(tooMany).path("data").path("errorCode").asText());
        assertEquals("$.line_items[0].quantity", body(tooMany).path("data").path("param").asText());
        assertEquals(1234, body(call("GET", BASE + "/" + id, null, seller)).path("data").path("totals").get(1).path("amount").asInt());
        assertEquals(400, call("POST", BASE, "{\"line_items\":[]}", seller).getResponse().getStatus());
        assertEquals(400, call("POST", BASE, "{", seller).getResponse().getStatus());
    }

    @Test void hugeQuantitiesKeepEveryDigit() throws Exception {
        String huge = "123456789012345678901234";
        String raw = call("POST", BASE, lines(first, huge), seller).getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(raw.contains("\"quantity\":" + huge), raw);
    }
}
