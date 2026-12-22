package com.team.shop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import com.team.shop.security.JwtUtil;
import com.team.shop.service.PhoneCodeSender;
import com.team.shop.service.PhoneLoginService;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AG-029 / AG-030 / AG-044: code login, the password set right after it, the address an Agent order was placed
 * without, and the gate that keeps such an order from shipping. The order comes from the real ACP endpoints.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:buyer_phone_web;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "shop.sms.outbox-dir=target/test-sms",
        "payment.require-https=false", "agent.merchant-api-key=phone-web-key",
        "agent.merchant-id=phone-web-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class BuyerPhoneWebApiIntegrationTest {
    private static final String PHONE = "13804809001";
    private static final String OTHER = "13804809002";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired JwtUtil jwt;
    long product;

    @BeforeEach
    void seed() {
        db.update("delete from phone_verification_code");
        if (db.queryForObject("select count(*) from logistics_carrier where code='SF'", Integer.class) == 0) {
            db.update("insert into logistics_carrier(code,name,sort_order) values('SF','顺丰',0)");
        }
        product = tx.execute(s -> {
            Category category = new Category("pw-" + UUID.randomUUID(), null);
            em.persist(category);
            Product p = Product.create("商品-" + UUID.randomUUID(), "描述", new BigDecimal("12.50"),
                    new BigInteger("100"), category);
            em.persist(p);
            em.flush();
            return p.getId();
        });
    }

    @Test
    void codeLoginCreatesTheAccountOnceAndNeverAnswersWithTheCode() throws Exception {
        String phone = "13804809003";
        JsonNode sent = call("POST", "/api/auth/phone/code", "{\"phone\":\"" + phone + "\"}", null, 200);
        String code = codeFor(phone);
        assertFalse(sent.toString().contains(code), sent.toString());
        assertEquals(42901, call("POST", "/api/auth/phone/code", "{\"phone\":\"" + phone + "\"}", null, 429)
                .get("code").asInt());

        String wrong = code.equals("000000") ? "000001" : "000000";
        assertEquals(40103, login(phone, wrong, 401).get("code").asInt());
        assertEquals(0, accounts(phone));

        JsonNode session = login(phone, code, 200).get("data");
        assertEquals("CUSTOMER", session.get("role").asText());
        assertEquals(phone, session.get("username").asText());
        assertEquals(1, accounts(phone));
        login(phone, code, 401); // used once

        assertEquals(session.get("userId").asLong(), signIn(phone).get("userId").asLong());
        assertEquals(1, accounts(phone));
    }

    @Test
    void aPasswordCanOnlyBeSetRightAfterACodeLogin() throws Exception {
        String phone = "13804809004";
        JsonNode session = signIn(phone);
        String body = "{\"newPassword\":\"New-Passw0rd!\"}";

        call("PUT", "/api/me/password", body, null, 401);
        String passwordToken = jwt.generate(session.get("userId").asLong(), "CUSTOMER", phone);
        assertEquals(40302, call("PUT", "/api/me/password", body, passwordToken, 403).get("code").asInt());
        call("PUT", "/api/me/password", "{\"newPassword\":\"short\"}", session.get("token").asText(), 400);
        call("PUT", "/api/me/password", body, session.get("token").asText(), 200);

        call("POST", "/api/auth/login", "{\"username\":\"" + phone + "\",\"password\":\"New-Passw0rd!\"}", null, 200);
    }

    @Test
    void anAgentOrderWithoutAnAddressCanBePaidButShipsOnlyAfterTheOwnerAddsOne() throws Exception {
        String orderId = placeAgentOrderWithoutAddress(PHONE);
        String owner = signIn(PHONE).get("token").asText();
        String stranger = signIn(OTHER).get("token").asText();
        String seller = jwt.generate("admin");
        String order = "/api/me/orders/" + orderId;

        assertTrue(call("GET", order, null, owner, 200).get("data").get("deliveryAddress").isNull());
        pay(orderId, owner);
        advance(orderId, "CONFIRM", "PAID", seller, 200);
        advance(orderId, "PREPARE", "CONFIRMED", seller, 200);

        JsonNode refused = ship(orderId, seller, 409);
        assertEquals(40941, refused.get("code").asInt());
        assertEquals("ADDRESS_REQUIRED", refused.get("data").get("reason").asText());
        assertEquals("PREPARED", status(orderId));
        assertEquals(0, db.queryForObject("select count(*) from order_logistics where order_id=?",
                Integer.class, Long.parseLong(orderId)));

        String address = "{\"recipient\":\"张三\",\"phone\":\"13800000000\",\"detail\":\"学正街 18 号\"}";
        assertEquals(40302, call("PUT", order + "/delivery-address", address, stranger, 403).get("code").asInt());
        call("PUT", order + "/delivery-address", "{\"recipient\":\" \",\"phone\":\"1\",\"detail\":\"x\"}", owner, 400);
        JsonNode saved = call("PUT", order + "/delivery-address", address, owner, 200).get("data");
        assertEquals("张三", saved.get("deliveryAddress").get("recipient").asText());
        call("PUT", order + "/delivery-address", address, owner, 409); // written once

        ship(orderId, seller, 200);
        assertEquals("SHIPPED", status(orderId));
    }

    @Test
    void codeLoginIsRefusedWhenNoDeliveryChannelIsConfigured() {
        PhoneLoginService off = new PhoneLoginService(null, new PhoneCodeSender(" "), null, null, null, null);
        var refused = assertThrows(com.team.shop.exception.ApiBusinessException.class, () -> off.sendCode(PHONE));
        assertEquals(503, refused.getStatus());
    }

    private String placeAgentOrderWithoutAddress(String phone) throws Exception {
        JsonNode session = acp("/checkout_sessions",
                "{\"line_items\":[{\"id\":\"" + product + "\",\"quantity\":1}]}", 201);
        JsonNode done = acp("/checkout_sessions/" + session.get("id").asText() + "/complete",
                "{\"buyer\":{\"phone\":\"" + phone + "\"}}", 200);
        // ACP's order.id is the order number; the Web routes use the row id that the permalink carries
        String permalink = done.get("order").get("permalink_url").asText();
        return permalink.replaceAll(".*/me/orders/(\\d+)/pay$", "$1");
    }

    private JsonNode acp(String path, String body, int status) throws Exception {
        MvcResult r = mvc.perform(MockMvcRequestBuilders.post(path)
                .header("Authorization", "Bearer phone-web-key").header("API-Version", "2026-11-19")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content(body)).andReturn();
        assertEquals(status, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode call(String method, String path, String body, String token, int status) throws Exception {
        var request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType("application/json").content(body);
        MvcResult r = mvc.perform(request).andReturn();
        String content = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(status, r.getResponse().getStatus(), content);
        return json.readTree(content);
    }

    private String codeFor(String phone) throws Exception {
        return Files.readString(Path.of("target/test-sms", phone + ".txt")).trim();
    }

    private JsonNode login(String phone, String code, int status) throws Exception {
        return call("POST", "/api/auth/phone/login",
                "{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}", null, status);
    }

    private JsonNode signIn(String phone) throws Exception {
        db.update("delete from phone_verification_code where phone_normalized=?", phone);
        call("POST", "/api/auth/phone/code", "{\"phone\":\"" + phone + "\"}", null, 200);
        return login(phone, codeFor(phone), 200).get("data");
    }

    private int accounts(String phone) {
        return db.queryForObject("select count(*) from customer where phone_normalized=?", Integer.class, phone);
    }

    private void pay(String orderId, String token) throws Exception {
        MvcResult started = mvc.perform(MockMvcRequestBuilders.post("/api/me/orders/" + orderId + "/payments")
                .header("Authorization", "Bearer " + token).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content("{\"method\":\"ALIPAY\"}")).andReturn();
        assertEquals(201, started.getResponse().getStatus(), started.getResponse().getContentAsString());
        String attempt = json.readTree(started.getResponse().getContentAsString()).get("data").get("attemptId").asText();
        call("POST", "/api/me/orders/" + orderId + "/payments/" + attempt + "/simulate-result",
                "{\"outcome\":\"SUCCESS\"}", token, 200);
    }

    private void advance(String orderId, String action, String expected, String token, int status) throws Exception {
        call("POST", "/api/admin/orders/" + orderId + "/actions",
                "{\"action\":\"" + action + "\",\"expectedStatus\":\"" + expected + "\"}", token, status);
    }

    private JsonNode ship(String orderId, String token, int status) throws Exception {
        return call("POST", "/api/admin/orders/" + orderId + "/actions",
                "{\"action\":\"SHIP\",\"expectedStatus\":\"PREPARED\",\"carrierCode\":\"SF\",\"trackingNo\":\"SF0001\"}",
                token, status);
    }

    private String status(String orderId) {
        return db.queryForObject("select status from shop_order where id=?", String.class, Long.parseLong(orderId));
    }
}
