package com.team.shop.agent.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.repository.MerchantPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:policy_controller_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=policy-controller-integration-secret-0123456789",
        "shop.admin.initial-password=Test-Pass-9931!",
        "shop.upload-dir=target/policy-it-uploads",
        "agent.merchant-id=policy-it", "agent.release-stage=4"})
@AutoConfigureMockMvc
class PolicyControllerIntegrationTest {
    private static final String BASE = "/api/admin/agent/knowledge";
    private static final String MERCHANT_SECRET = "policy-merchant-secret-93b7";
    private static final String DEEPSEEK_SECRET = "sk-policy-deepseek-secret-8d21";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("agent.merchant-api-key", () -> MERCHANT_SECRET);
        registry.add("agent.deepseek.api-key", () -> DEEPSEEK_SECRET);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MerchantPolicyRepository policies;

    @BeforeEach
    void clean() {
        policies.deleteAll();
    }

    private String sellerToken() throws Exception {
        MvcResult result = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}"))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(text(result)).path("data").path("token").asText();
    }

    private String customerToken() throws Exception {
        String suffix = String.valueOf(System.nanoTime() % 1_000_000_000L);
        String username = "policy_buyer_" + suffix;
        String phone = "13" + String.format("%09d", Long.parseLong(suffix));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"buyer-pass-8\",\"phone\":\"" + phone + "\"}"));
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"buyer-pass-8\"}"))
                .andReturn();
        return json.readTree(text(login)).path("data").path("token").asText();
    }

    private static String text(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult send(String method, String path, String body, String token) throws Exception {
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                org.springframework.http.HttpMethod.valueOf(method), path);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder).andReturn();
    }

    private JsonNode okData(MvcResult result) throws Exception {
        assertEquals(200, result.getResponse().getStatus(), text(result));
        JsonNode body = json.readTree(text(result));
        assertEquals(0, body.path("code").asInt(), text(result));
        return body.path("data");
    }

    @Test
    void sellerMaintainsFiveCategoryKnowledgeVersionsAndDrafts() throws Exception {
        String token = sellerToken();

        JsonNode created = okData(send("POST", BASE,
                "{\"category\":\"CUSTOMIZATION\",\"title\":\"定制规则与工期\",\"content\":\"限12个字，增加3个工作日。\",\"published\":true}",
                token));
        long id = created.path("id").asLong();
        assertEquals("CUSTOMIZATION", created.path("category").asText());
        assertTrue(created.path("published").asBoolean());
        assertEquals(0, created.path("version").asLong());
        assertFalse(created.path("createdAt").asText().isBlank());
        assertFalse(created.path("updatedAt").asText().isBlank());

        JsonNode draft = okData(send("POST", BASE,
                "{\"category\":\"MATERIAL_CRAFT\",\"title\":\"未发布材质草稿\",\"content\":\"内部草稿内容\",\"published\":false}",
                token));
        assertFalse(draft.path("published").asBoolean());

        JsonNode all = okData(send("GET", BASE, null, token));
        assertEquals(2, all.size(), "seller sees published rows and drafts");
        List<String> categories = new ArrayList<>();
        all.forEach(row -> categories.add(row.path("category").asText()));
        assertEquals(List.of("CUSTOMIZATION", "MATERIAL_CRAFT"), categories);

        JsonNode edited = okData(send("PUT", BASE + "/" + id,
                "{\"title\":\"定制规则与工期\",\"content\":\"限20个英文字符或12个中文字符，增加3个工作日。\",\"published\":false}",
                token));
        assertEquals(1, edited.path("version").asLong(), "edit increments the optimistic version");
        assertFalse(edited.path("published").asBoolean());
        assertTrue(edited.path("content").asText().contains("12个中文"));

        JsonNode republished = okData(send("PUT", BASE + "/" + id,
                "{\"title\":\"定制规则与工期\",\"content\":\"限20个英文字符或12个中文字符，增加3个工作日。\",\"published\":true}",
                token));
        assertEquals(2, republished.path("version").asLong());
        assertTrue(republished.path("published").asBoolean());

        JsonNode material = okData(send("GET", BASE + "?category=MATERIAL_CRAFT", null, token));
        assertEquals(1, material.size());
        assertEquals("未发布材质草稿", material.get(0).path("title").asText());
        JsonNode drafts = okData(send("GET", BASE + "?published=false", null, token));
        assertEquals(1, drafts.size());
        assertEquals("MATERIAL_CRAFT", drafts.get(0).path("category").asText());
        JsonNode both = okData(send("GET", BASE + "?category=MATERIAL_CRAFT&published=false", null, token));
        assertEquals(1, both.size());

        okData(send("DELETE", BASE + "/" + id, null, token));
        assertEquals(1, okData(send("GET", BASE, null, token)).size());
        assertEquals(404, send("DELETE", BASE + "/" + id, null, token).getResponse().getStatus());
    }

    @Test
    void duplicateTitleConflictsInsideOneCategoryButIsAllowedInAnother() throws Exception {
        String token = sellerToken();
        okData(send("POST", BASE,
                "{\"category\":\"AFTER_SALE\",\"title\":\"退换规则\",\"content\":\"按商品行申请\",\"published\":true}", token));

        MvcResult duplicate = send("POST", BASE,
                "{\"category\":\"AFTER_SALE\",\"title\":\"退换规则\",\"content\":\"另一条内容\",\"published\":false}", token);
        assertEquals(409, duplicate.getResponse().getStatus(), text(duplicate));
        assertNotEquals(0, json.readTree(text(duplicate)).path("code").asInt());

        JsonNode otherCategory = okData(send("POST", BASE,
                "{\"category\":\"PAYMENT\",\"title\":\"退换规则\",\"content\":\"同名但不同类目\",\"published\":true}", token));
        assertEquals("PAYMENT", otherCategory.path("category").asText());

        long secondId = otherCategory.path("id").asLong();
        MvcResult updateConflict = send("PUT", BASE + "/" + secondId,
                "{\"title\":\"退换规则\",\"content\":\"改回售后类目冲突\",\"published\":true}", token);
        assertEquals(200, updateConflict.getResponse().getStatus(), "category is immutable, so keeping the same title is fine");
    }

    @Test
    void invalidInputIsRejectedWithReadableErrorsAndMissingRowsAre404() throws Exception {
        String token = sellerToken();
        for (String body : List.of(
                "{\"category\":\"UNKNOWN\",\"title\":\"标题\",\"content\":\"内容\",\"published\":true}",
                "{\"category\":\"SHIPPING\",\"title\":\"   \",\"content\":\"内容\",\"published\":true}",
                "{\"category\":\"SHIPPING\",\"title\":\"标题\",\"content\":\"   \",\"published\":true}",
                "{\"category\":\"SHIPPING\",\"title\":\"标题\",\"content\":\"" + "长".repeat(4001) + "\",\"published\":true}")) {
            MvcResult result = send("POST", BASE, body, token);
            assertEquals(400, result.getResponse().getStatus(), body);
            JsonNode error = json.readTree(text(result));
            assertNotEquals(0, error.path("code").asInt());
            assertFalse(error.path("message").asText().isBlank());
            assertFalse(error.path("message").asText().contains("失败"), "must not use vague failure wording");
        }
        MvcResult missing = send("PUT", BASE + "/999999",
                "{\"title\":\"标题\",\"content\":\"内容\",\"published\":true}", token);
        assertEquals(404, missing.getResponse().getStatus(), text(missing));
        assertEquals(400, send("GET", BASE + "?category=NOT_REAL", null, token).getResponse().getStatus());
    }

    @Test
    void knowledgeEndpointsRequireSellerJwtAndNeverReturnSecrets() throws Exception {
        MvcResult anonymous = send("GET", BASE, null, null);
        assertEquals(401, anonymous.getResponse().getStatus());

        String buyer = customerToken();
        MvcResult asBuyer = send("GET", BASE, null, buyer);
        assertTrue(asBuyer.getResponse().getStatus() == 401 || asBuyer.getResponse().getStatus() == 403,
                "buyer must not access seller knowledge, got " + asBuyer.getResponse().getStatus());

        String seller = sellerToken();
        okData(send("POST", BASE,
                "{\"category\":\"PAYMENT\",\"title\":\"支付方式\",\"content\":\"银行卡、信用卡、支付宝、微信\",\"published\":true}",
                seller));
        String raw = text(send("GET", BASE, null, seller));
        assertFalse(raw.contains(MERCHANT_SECRET));
        assertFalse(raw.contains(DEEPSEEK_SECRET));
        assertFalse(raw.contains("password"));
    }
}
