package com.team.shop;

import com.team.shop.domain.ChatAuditSource;
import com.team.shop.domain.PolicyCategory;
import com.team.shop.entity.AgentChatAuditLog;
import com.team.shop.entity.MerchantPolicy;
import com.team.shop.exception.BizException;
import com.team.shop.repository.AgentChatAuditLogRepository;
import com.team.shop.repository.MerchantPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AG-017 / PB-AG11: the knowledge and audit model the stage-4 tasks build on. Runs on H2 by default; to run it against
 * MySQL, load db/schema.sql into an empty database and pass -Dox.ag017.db.url, .driver, .user, .password and
 * -Dox.ag017.db.ddl=none.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=${ox.ag017.db.url:jdbc:h2:mem:agent_knowledge;MODE=MySQL;DB_CLOSE_DELAY=-1}",
        "spring.datasource.driver-class-name=${ox.ag017.db.driver:org.h2.Driver}",
        "spring.datasource.username=${ox.ag017.db.user:sa}", "spring.datasource.password=${ox.ag017.db.password:}",
        "spring.jpa.hibernate.ddl-auto=${ox.ag017.db.ddl:create-drop}", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!"})
class AgentKnowledgeAuditModelTest {
    @Autowired MerchantPolicyRepository policies;
    @Autowired AgentChatAuditLogRepository audits;

    @BeforeEach
    void clean() {
        audits.deleteAll();
        policies.deleteAll();
    }

    @Test
    void draftsAreInvisibleToTheReadOnlyQueries() {
        policies.save(new MerchantPolicy(PolicyCategory.AFTER_SALE, "售后", "每个商品行一次", true));
        policies.save(new MerchantPolicy(PolicyCategory.AFTER_SALE, "草稿", "未发布内容", false));
        policies.save(new MerchantPolicy(PolicyCategory.PAYMENT, "支付", "四种线上支付", true));

        assertEquals(List.of("售后", "支付"), titles(policies.findByPublishedTrueOrderByCategoryAscIdAsc())
                .stream().sorted().toList());
        assertEquals(List.of("售后"),
                titles(policies.findByPublishedTrueAndCategoryOrderByIdAsc(PolicyCategory.AFTER_SALE)));
        assertEquals(3, policies.findAllByOrderByCategoryAscIdAsc().size(), "the seller still sees drafts");
    }

    @Test
    void everyEditMovesVersionAndUpdateTime() {
        MerchantPolicy saved = policies.saveAndFlush(new MerchantPolicy(PolicyCategory.SHIPPING, "配送", "48 小时内发货", true));
        saved.edit("配送", "24 小时内发货", false);
        MerchantPolicy updated = policies.saveAndFlush(saved);

        assertEquals(1, updated.getVersion());
        assertEquals("24 小时内发货", updated.getContent());
        assertFalse(updated.isPublished());
        assertFalse(updated.getUpdatedAt().isBefore(updated.getCreatedAt()));
        assertThrows(BizException.class, () -> updated.edit(" ", "x", true));
        assertThrows(BizException.class, () -> updated.edit("配送", "长".repeat(MerchantPolicy.MAX_CONTENT + 1), true));
    }

    @Test
    void auditKeepsFlagsAndCanBeFiltered() {
        audits.save(AgentChatAuditLog.blocked(ChatAuditSource.PLATFORM, "acp-platform", "s-1", 3, "WRITE_ACTION"));
        audits.save(AgentChatAuditLog.modelCall(ChatAuditSource.PLATFORM, "acp-platform", "s-1", 1200, "deepseek",
                "deepseek-chat", 100, 20, "req-1", null).traceId("trace-1"));
        audits.save(AgentChatAuditLog.fallbackOnly(ChatAuditSource.SANDBOX, null, "s".repeat(2000), 7100, "TIMEOUT")
                .faultInjected("TIMEOUT"));
        var all = PageRequest.of(0, 10);

        assertEquals(3, audits.search(null, null, null, null, all).getTotalElements());
        AgentChatAuditLog blocked = audits.search(null, null, null, true, all).getContent().get(0);
        assertFalse(blocked.isModelCalled());
        assertEquals("WRITE_ACTION", blocked.getGuardReason());
        AgentChatAuditLog called = audits.search(ChatAuditSource.PLATFORM, "s-1", false, false, all).getContent().get(0);
        assertTrue(called.isModelCalled());
        assertEquals("req-1", called.getUpstreamRequestId());
        assertEquals("TIMEOUT", audits.search(ChatAuditSource.SANDBOX, null, true, null, all)
                .getContent().get(0).getFaultInjected());
        assertThrows(IllegalStateException.class, () -> AgentChatAuditLog
                .blocked(ChatAuditSource.PLATFORM, "m", "s", 1, "x").faultInjected("TIMEOUT"));
    }

    private static List<String> titles(List<MerchantPolicy> rows) {
        return rows.stream().map(MerchantPolicy::getTitle).toList();
    }
}
