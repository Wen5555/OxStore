package com.team.shop.repository;

import com.team.shop.domain.CheckoutSessionStatus;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.Customer;
import com.team.shop.entity.IdempotencyRecord;
import com.team.shop.entity.OrderDeliveryAddress;
import com.team.shop.entity.ShopOrder;
import com.team.shop.exception.BizException;
import com.team.shop.exception.StateConflictException;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AG-015：结算会话与幂等回执实体在 H2 上的映射检查（形状、唯一键、领域规则、查询）。
 * 触发器、CHECK、保留期删除限制和订单一单一会话只能在 MySQL 上验证，见 scripts/verify_agent_v11_database.py。
 */
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oxstore_agent_checkout;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AgentCheckoutIdempotencyRepositoryTest {
    private static final String LINES = "[{\"id\":\"1\",\"quantity\":2,\"unit_price\":1999}]";
    private static final String DIGEST = "a".repeat(64);
    private static final String BODY = "{\"id\":\"cs_1\",\"status\":\"in_progress\"}";

    @Autowired private EntityManager em;
    @Autowired private CheckoutSessionRepository sessions;
    @Autowired private IdempotencyRecordRepository receipts;
    private int sequence;

    private CheckoutSession session() {
        CheckoutSession s = CheckoutSession.open("cs_" + (++sequence), "merchant-1", "{\"phone\":\"13800000000\"}", LINES, 3998);
        em.persist(s);
        return s;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private IdempotencyRecord receipt(String merchant, String path, String key, CheckoutSession s) {
        return IdempotencyRecord.store(merchant, "POST", path, key, DIGEST, 201, BODY, s);
    }

    // ------------------------------------------------------------------ checkout session

    @Test
    void sessionRoundTripsAndStartsInProgress() {
        CheckoutSession s = session();
        em.flush();
        em.clear();
        CheckoutSession loaded = sessions.findByPublicId(s.getPublicId()).orElseThrow();

        assertEquals(CheckoutSessionStatus.IN_PROGRESS, loaded.getStatus());
        assertEquals("CNY", loaded.getCurrency());
        assertEquals(LINES, loaded.getLinesJson());
        assertEquals(3998, loaded.getTotalCents());
        assertNull(loaded.getOrderId());
        assertNull(loaded.terminalAt());
        assertNotNull(loaded.getUpdatedAt());
        assertTrue(sessions.findByPublicIdForUpdate(s.getPublicId()).isPresent());
        assertTrue(sessions.findByPublicId("cs_missing").isEmpty());
    }

    @Test
    void publicIdIsUnique() {
        session();
        CheckoutSession dup = CheckoutSession.open("cs_1", "merchant-1", null, LINES, 100);
        assertThrows(ConstraintViolationException.class, () -> em.persist(dup));
    }

    @Test
    void invalidContentIsRejectedAndLeavesTheSessionUnchanged() {
        assertThrows(BizException.class, () -> CheckoutSession.open("x", "m", null, LINES, 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", " ", null, LINES, 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", "m", null, "[]", 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", "m", null, "{}", 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", "m", null, "not json", 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", "m", "[]", LINES, 1));
        assertThrows(BizException.class, () -> CheckoutSession.open("cs_ok", "m", null, LINES, 0));

        CheckoutSession s = session();
        assertThrows(BizException.class, () -> s.replace("{\"phone\":\"13900000000\"}", "[]", 5));
        assertEquals(LINES, s.getLinesJson());
        assertEquals("{\"phone\":\"13800000000\"}", s.getBuyerJson());
        assertEquals(3998, s.getTotalCents());
    }

    @Test
    void inProgressSessionIsReplacedAsAWhole() {
        CheckoutSession s = session();
        s.replace(null, "[{\"id\":\"2\",\"quantity\":1,\"unit_price\":500}]", 500);
        assertEquals("{}", s.getBuyerJson());
        assertEquals(500, s.getTotalCents());
    }

    @Test
    void terminalSessionsRefuseFurtherChanges() {
        CheckoutSession canceled = session();
        canceled.cancel(LocalDateTime.of(2026, 12, 1, 10, 0));
        assertEquals(CheckoutSessionStatus.CANCELED, canceled.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 0), canceled.terminalAt());
        assertThrows(StateConflictException.class, () -> canceled.replace(null, LINES, 1));
        assertThrows(StateConflictException.class, () -> canceled.cancel(LocalDateTime.now()));
        assertThrows(StateConflictException.class, () -> canceled.complete(1L, LocalDateTime.now()));

        CheckoutSession done = session();
        assertThrows(BizException.class, () -> done.complete(null, LocalDateTime.now()));
        done.complete(7L, LocalDateTime.of(2026, 12, 2, 9, 0));
        assertEquals(CheckoutSessionStatus.COMPLETED, done.getStatus());
        assertEquals(7L, done.getOrderId());
        assertThrows(StateConflictException.class, () -> done.cancel(LocalDateTime.now()));
    }

    // ------------------------------------------------------------------ order <-> session link

    private ShopOrder order(Customer c) {
        return ShopOrder.createChallengeC(UUID.randomUUID().toString(), c, new BigDecimal("39.98"),
                LocalDateTime.of(2026, 12, 1, 10, 0), new OrderDeliveryAddress("张三", "13800000000", null, "某路 1 号"));
    }

    private Customer customer() {
        Customer c = new Customer("buyer" + (++sequence), "hash", "13800000000", null, LocalDateTime.of(2026, 12, 1, 9, 0));
        em.persist(c);
        return c;
    }

    @Test
    void oneSessionCreatesAtMostOneOrder() {
        CheckoutSession s = session();
        Customer c = customer();
        ShopOrder first = order(c);
        first.linkCheckoutSession(s.getId());
        em.persist(first);
        em.flush();
        em.clear();
        assertEquals(s.getId(), em.find(ShopOrder.class, first.getId()).getCheckoutSessionId());

        ShopOrder second = order(c);
        second.linkCheckoutSession(s.getId());
        assertThrows(ConstraintViolationException.class, () -> em.persist(second));
    }

    @Test
    void ordinaryWebOrdersHaveNoSessionAndTheLinkIsSetOnce() {
        Customer c = customer();
        ShopOrder web = order(c);
        em.persist(web);
        assertNull(web.getCheckoutSessionId());
        assertThrows(IllegalStateException.class, () -> web.linkCheckoutSession(1L));

        ShopOrder fresh = order(c);
        fresh.linkCheckoutSession(5L);
        assertThrows(IllegalStateException.class, () -> fresh.linkCheckoutSession(6L));
    }

    // ------------------------------------------------------------------ idempotency record

    @Test
    void receiptKeepsTheFirstResponseAndIsUniquePerScope() {
        String key = key();
        IdempotencyRecord first = receipt("merchant-1", "/carts", key, null);
        em.persist(first);
        em.flush();
        em.clear();
        IdempotencyRecord found = receipts.findByMerchantIdAndHttpMethodAndResourcePathAndIdempotencyKey(
                "merchant-1", "POST", "/carts", key).orElseThrow();
        assertEquals(201, found.getResponseStatus());
        assertEquals(BODY, found.getResponseBody());
        assertTrue(found.isReplayOf(DIGEST.toUpperCase()));
        assertFalse(found.isReplayOf("b".repeat(64)));
        assertTrue(receipts.findScopeForUpdate("merchant-1", "POST", "/carts", key).isPresent());

        // the same key on another merchant, path or method is a different scope
        em.persist(receipt("merchant-2", "/carts", key, null));
        em.persist(receipt("merchant-1", "/carts/9/cancel", key, null));
        em.persist(IdempotencyRecord.store("merchant-1", "PUT", "/carts", key, DIGEST, 200, BODY, null));
        em.flush();

        assertThrows(ConstraintViolationException.class, () -> em.persist(receipt("merchant-1", "/carts", key, null)));
    }

    @Test
    void onlySuccessfulWellFormedResponsesAreStored() {
        String k = key();
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", k, DIGEST, 400, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", k, DIGEST, 500, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", k, DIGEST, 201, "not json", null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", k, DIGEST, 201, "", null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", "not-a-uuid", DIGEST, 201, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts", k, "short", 201, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "carts", k, DIGEST, 201, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "POST", "/carts?x=1", k, DIGEST, 201, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store("m", "post", "/carts", k, DIGEST, 201, BODY, null));
        assertThrows(BizException.class, () -> IdempotencyRecord.store(" ", "POST", "/carts", k, DIGEST, 201, BODY, null));
        assertEquals(200, IdempotencyRecord.store("m", "POST", "/carts", k, DIGEST, 200, BODY, null).getResponseStatus());
    }

    @Test
    void retentionFollowsTheSessionNotTheCreationTime() {
        IdempotencyRecord plain = receipt("m", "/carts", key(), null);
        assertEquals(plain.getCreatedAt().plusHours(24), plain.getExpiresAt());

        CheckoutSession live = session();
        IdempotencyRecord duringSession = receipt("m", "/checkout_sessions/cs_1", key(), live);
        assertNull(duringSession.getExpiresAt(), "an in-progress session keeps its receipts without an expiry");
        assertEquals(live.getId(), duringSession.getCheckoutSessionId());

        CheckoutSession ended = session();
        ended.cancel(LocalDateTime.of(2026, 12, 3, 8, 0));
        IdempotencyRecord afterEnd = receipt("m", "/checkout_sessions/cs_2/cancel", key(), ended);
        assertEquals(LocalDateTime.of(2026, 12, 4, 8, 0), afterEnd.getExpiresAt());
    }

    @Test
    void cleanUpRemovesOnlyExpiredRows() {
        IdempotencyRecord old = receipt("m", "/carts", key(), null);
        IdempotencyRecord inSession = receipt("m", "/checkout_sessions/cs_1", key(), session());
        em.persist(old);
        em.persist(inSession);
        em.flush();

        assertEquals(0, receipts.deleteExpired(old.getCreatedAt().plusHours(23)));
        assertEquals(1, receipts.deleteExpired(old.getCreatedAt().plusHours(25)));
        assertEquals(0, receipts.deleteExpired(LocalDateTime.of(2100, 1, 1, 0, 0)), "no expiry means never cleaned");
        em.clear();
        assertTrue(receipts.findById(inSession.getId()).isPresent());
    }
}
