package com.team.shop.agent.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.chat.FactVerifier;
import com.team.shop.agent.llm.DeepSeekClient;
import com.team.shop.agent.llm.DeepSeekResult;
import com.team.shop.domain.ChatAuditSource;
import com.team.shop.entity.AgentChatAuditLog;
import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import com.team.shop.repository.AgentChatAuditLogRepository;
import jakarta.persistence.EntityManager;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit_sandbox_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=audit-sandbox-integration-secret-0123456789",
        "shop.admin.initial-password=Test-Pass-9931!",
        "shop.upload-dir=target/audit-sandbox-it-uploads",
        "agent.merchant-id=audit-sandbox-it", "agent.release-stage=4",
        "agent.deepseek.model=deepseek-chat", "agent.deepseek.timeout-ms=7000",
        "agent.sandbox.fault-injection-enabled=true"})
@AutoConfigureMockMvc
class AgentAuditSandboxIntegrationTest {
    private static final String MERCHANT_SECRET = "audit-sandbox-merchant-secret-8e11";
    private static final String DEEPSEEK_SECRET = "sk-audit-sandbox-deepseek-secret-2c73";
    private static final String AUDIT = "/api/admin/agent/audit-logs";
    private static final String SANDBOX = "/api/admin/agent/sandbox/chat";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("agent.merchant-api-key", () -> MERCHANT_SECRET);
        registry.add("agent.deepseek.api-key", () -> DEEPSEEK_SECRET);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired AgentChatAuditLogRepository audits;
    @MockBean DeepSeekClient deepSeek;
    @SpyBean FactVerifier factVerifier;

    private long standardId;

    @BeforeEach
    void seed() {
        db.update("delete from agent_idempotency_record");
        audits.deleteAll();
        db.update("delete from product_image");
        db.update("delete from product");
        db.update("delete from logistics_carrier");
        db.update("insert into logistics_carrier(code,name,sort_order) values('SF','顺丰',1)");
        standardId = tx.execute(status -> {
            Category category = new Category("审计沙箱-" + UUID.randomUUID(), null);
            em.persist(category);
            Product std = Product.create("AG048-标准保温杯-足库存10", "<p>316不锈钢内胆。</p>",
                    new BigDecimal("12.50"), BigInteger.TEN, category);
            std.assignCatalog("AG048-SKU-STD10", "AG048-SPU-MUG01", Map.of("material", "316不锈钢"), false);
            em.persist(std);
            em.flush();
            return std.getId();
        });
        reset(deepSeek);
        when(deepSeek.complete(anyString(), anyString())).thenReturn(
                DeepSeekResult.success("AG048标准保温杯售价12.50元，当前库存10件。", "deepseek-chat",
                        120, 30, "req-sandbox-ok"));
    }

    private String sellerToken() throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}"))
                .andReturn();
        return json.readTree(text(result)).path("data").path("token").asText();
    }

    private String buyerToken() throws Exception {
        String suffix = String.valueOf(System.nanoTime() % 1_000_000_000L);
        String username = "audit_buyer_" + suffix;
        String phone = "13" + String.format("%09d", Long.parseLong(suffix));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"buyer-pass-8\",\"phone\":\"" + phone + "\"}"));
        MvcResult login = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"buyer-pass-8\"}"))
                .andReturn();
        return json.readTree(text(login)).path("data").path("token").asText();
    }

    private static String text(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult get(String path, String token) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return mvc.perform(request).andReturn();
    }

    private MvcResult postJson(String path, String body, String token) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .contentType("application/json;charset=UTF-8").content(body.getBytes(StandardCharsets.UTF_8));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return mvc.perform(request).andReturn();
    }

    @Test
    void sellerCanFilterAndPageSanitizedAuditRowsNewestFirst() throws Exception {
        audits.save(AgentChatAuditLog.modelCall(ChatAuditSource.PLATFORM, "m", "s-a", 100, "deepseek",
                "deepseek-chat", 10, 5, "req-a", null));
        audits.save(AgentChatAuditLog.blocked(ChatAuditSource.PLATFORM, "m", "s-b", 2, "INJECTION"));
        audits.save(AgentChatAuditLog.fallbackOnly(ChatAuditSource.SANDBOX, null, "s-c", 50, "TIMEOUT")
                .faultInjected("TIMEOUT"));
        audits.save(AgentChatAuditLog.modelCall(ChatAuditSource.PLATFORM, "m", "s-d", 200, "deepseek",
                "deepseek-chat", 20, 8, "req-d", "VERIFICATION_FAILED"));
        String token = sellerToken();

        MvcResult all = get(AUDIT + "?page=1&size=2", token);
        assertEquals(200, all.getResponse().getStatus(), text(all));
        JsonNode data = json.readTree(text(all)).path("data");
        assertEquals(4, data.path("total").asInt());
        assertEquals(2, data.path("pages").asInt());
        assertEquals(2, data.path("items").size());
        assertEquals("s-d", data.path("items").get(0).path("sessionId").asText());
        assertEquals("s-c", data.path("items").get(1).path("sessionId").asText());
        JsonNode row = data.path("items").get(0);
        assertTrue(row.path("modelCalled").asBoolean());
        assertEquals(200, row.path("latencyMs").asInt());
        assertEquals("VERIFICATION_FAILED", row.path("fallbackReason").asText());
        assertFalse(row.has("question"));
        assertFalse(row.has("answer"));
        assertFalse(row.has("prompt"));
        assertFalse(text(all).contains(MERCHANT_SECRET));
        assertFalse(text(all).contains(DEEPSEEK_SECRET));

        JsonNode sandbox = json.readTree(text(get(AUDIT + "?source=SANDBOX&fallbackUsed=true", token))).path("data");
        assertEquals(1, sandbox.path("total").asInt());
        assertEquals("TIMEOUT", sandbox.path("items").get(0).path("faultInjected").asText());
        JsonNode guard = json.readTree(text(get(AUDIT + "?sessionId=s-b&guardBlocked=true", token))).path("data");
        assertEquals(1, guard.path("total").asInt());
        assertEquals("INJECTION", guard.path("items").get(0).path("guardReason").asText());
        assertEquals(400, get(AUDIT + "?page=0", token).getResponse().getStatus());
        assertEquals(400, get(AUDIT + "?size=101", token).getResponse().getStatus());
        assertEquals(400, get(AUDIT + "?source=NOT_REAL", token).getResponse().getStatus());
    }

    @Test
    void auditSandboxAndStatusRequireSellerAndNeverExposeSecrets() throws Exception {
        assertEquals(401, get(AUDIT, null).getResponse().getStatus());
        assertEquals(401, postJson(SANDBOX, "{}", null).getResponse().getStatus());
        String buyer = buyerToken();
        int buyerAudit = get(AUDIT, buyer).getResponse().getStatus();
        int buyerSandbox = postJson(SANDBOX, "{}", buyer).getResponse().getStatus();
        int buyerStatus = get("/api/admin/agent/status", buyer).getResponse().getStatus();
        assertTrue(buyerAudit == 401 || buyerAudit == 403, "buyer audit status=" + buyerAudit);
        assertTrue(buyerSandbox == 401 || buyerSandbox == 403, "buyer sandbox status=" + buyerSandbox);
        assertTrue(buyerStatus == 401 || buyerStatus == 403, "buyer status status=" + buyerStatus);

        String seller = sellerToken();
        MvcResult status = get("/api/admin/agent/status", seller);
        assertEquals(200, status.getResponse().getStatus(), text(status));
        String raw = text(status);
        assertFalse(raw.contains(MERCHANT_SECRET));
        assertFalse(raw.contains(DEEPSEEK_SECRET));
        JsonNode data = json.readTree(raw).path("data");
        assertTrue(data.path("deepseek").path("configured").asBoolean());
        assertEquals("deepseek", data.path("deepseek").path("provider").asText());
        assertEquals("deepseek-chat", data.path("deepseek").path("model").asText());
        assertTrue(data.path("deepseek").path("baseUrlConfigured").asBoolean());
        assertEquals(7000, data.path("deepseek").path("timeoutMs").asInt());
        assertTrue(data.path("sandboxFaultInjectionEnabled").asBoolean());
    }

    @Test
    void sandboxNormalQuestionUsesSourceSandboxAndReturnsTheSameAuditFlagsWithoutBusinessWrites() throws Exception {
        String token = sellerToken();
        Map<String, Object> before = protectedSnapshot();
        String body = "{\"session_id\":\"sb-normal\",\"question\":\"AG048标准保温杯价格和库存是多少？\","
                + "\"context\":{\"product_id\":\"" + standardId + "\"}}";

        MvcResult result = postJson(SANDBOX, body, token);

        assertEquals(200, result.getResponse().getStatus(), text(result));
        JsonNode data = json.readTree(text(result)).path("data");
        assertTrue(data.path("answer").asText().contains("12.50"));
        assertEquals(List.of(String.valueOf(standardId)), json.convertValue(data.path("products"), List.class));
        JsonNode audit = data.path("audit");
        assertEquals("SANDBOX", audit.path("source").asText());
        assertTrue(audit.path("merchantId").isNull() || audit.path("merchantId").isMissingNode());
        assertTrue(audit.path("modelCalled").asBoolean());
        assertFalse(audit.path("fallbackUsed").asBoolean());
        assertFalse(audit.path("guardBlocked").asBoolean());
        assertEquals("deepseek", audit.path("provider").asText());
        assertEquals("req-sandbox-ok", audit.path("upstreamRequestId").asText());
        assertTrue(audit.path("latencyMs").asInt() >= 0);
        assertFalse(audit.path("createdAt").asText().isBlank());
        assertFalse(text(result).contains(MERCHANT_SECRET));
        assertFalse(text(result).contains(DEEPSEEK_SECRET));

        List<AgentChatAuditLog> rows = audits.findAll();
        assertEquals(1, rows.size());
        assertEquals(ChatAuditSource.SANDBOX, rows.get(0).getSource());
        assertNull(rows.get(0).getMerchantId());
        assertEquals(before, protectedSnapshot());
    }

    @Test
    void sandboxCanInjectAllFourFaultsAsCanonicalFallbacksWithNoBusinessWrites() throws Exception {
        String token = sellerToken();
        Map<String, Object> before = protectedSnapshot();
        clearInvocations(factVerifier);
        int count = 0;
        for (String fault : List.of("TIMEOUT", "RATE_LIMITED", "UPSTREAM_ERROR", "VERIFICATION_FAILED")) {
            String body = "{\"session_id\":\"sb-fault-" + fault + "\","
                    + "\"question\":\"AG048标准保温杯价格和库存是多少？\","
                    + "\"context\":{\"product_id\":\"" + standardId + "\"},\"fault\":\"" + fault + "\"}";
            MvcResult result = postJson(SANDBOX, body, token);
            assertEquals(200, result.getResponse().getStatus(), fault + " -> " + text(result));
            JsonNode data = json.readTree(text(result)).path("data");
            assertTrue(data.path("answer").asText().contains("12.50"), data.toString());
            JsonNode audit = data.path("audit");
            assertEquals("SANDBOX", audit.path("source").asText());
            assertFalse(audit.path("modelCalled").asBoolean());
            assertTrue(audit.path("fallbackUsed").asBoolean());
            assertEquals(fault, audit.path("fallbackReason").asText());
            assertEquals(fault, audit.path("faultInjected").asText());
            assertFalse(audit.path("guardBlocked").asBoolean());
            count++;
            assertEquals(count, audits.count());
        }
        ArgumentCaptor<String> tampered = ArgumentCaptor.forClass(String.class);
        verify(factVerifier, times(1)).verify(tampered.capture(), anyList(), anyList());
        assertTrue(tampered.getValue().contains("0.01元"), tampered.getValue());
        assertTrue(factVerifier.verify(tampered.getValue(), List.of(
                new com.team.shop.agent.tools.ProductFact(String.valueOf(standardId), null, null,
                        "AG048-标准保温杯-足库存10", 1250, BigInteger.TEN, null, null, Map.of(), false,
                        true, true, true, null)), List.of()).reason() != null,
                "the synthetic sandbox output must actually fail FactVerifier");
        verifyNoInteractions(deepSeek);
        assertEquals(before, protectedSnapshot());
        assertEquals(400, postJson(SANDBOX,
                "{\"question\":\"测试\",\"fault\":\"SOMETHING_ELSE\"}", token).getResponse().getStatus());
        assertEquals(400, postJson(SANDBOX, "{\"session_id\":\"x\",\"question\":\"   \"}", token)
                .getResponse().getStatus(), "invalid sandbox input should use the Web error envelope");
    }

    private Map<String, Object> protectedSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        for (String table : List.of("product", "shop_order", "order_item", "cart_item", "after_sale_application")) {
            snapshot.put(table, db.queryForObject("select count(*) from " + table, Integer.class));
        }
        snapshot.put("product_rows", db.queryForList("select id, price, stock, status from product order by id"));
        return snapshot;
    }
}
