package com.team.shop.repository;

import com.team.shop.domain.ContractVersion;
import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.Customer;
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
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V12：Agent 订单（契约 A）的实体映射、补地址、生命周期判断和到期扫描（H2）。
 * CHECK、触发器与“补一次地址”的数据库规则只能在 MySQL 上验证，见 scripts/verify_agent_v12_database.py。
 */
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oxstore_agent_order_a;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AgentOrderContractRepositoryTest {
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final String LINES = "[{\"id\":\"1\",\"quantity\":1,\"unit_price\":1999}]";

    @Autowired private EntityManager em;
    @Autowired private ShopOrderRepository orders;
    private int sequence;

    private Customer customer() {
        Customer c = new Customer("buyer" + (++sequence), "hash", "13800000000", null, T0);
        em.persist(c);
        return c;
    }

    private CheckoutSession session() {
        CheckoutSession s = CheckoutSession.open("cs_" + (++sequence), "acp-platform", null, LINES, 1999);
        em.persist(s);
        return s;
    }

    private ShopOrder agentOrder(OrderDeliveryAddress address) {
        return ShopOrder.createAgentOrder(UUID.randomUUID().toString(), customer(), new BigDecimal("19.99"), T0,
                session().getId(), address);
    }

    private static OrderDeliveryAddress address() {
        return new OrderDeliveryAddress("张三", "13900000000", null, "某路 1 号");
    }

    private ShopOrder reload(ShopOrder o) {
        em.flush();
        em.clear();
        return em.find(ShopOrder.class, o.getId());
    }

    @Test
    void anAgentOrderMayBeCreatedWithoutAnAddress() {
        ShopOrder o = agentOrder(null);
        em.persist(o);
        ShopOrder loaded = reload(o);

        assertEquals(ContractVersion.A, loaded.getContractVersion());
        assertTrue(loaded.isAgent());
        assertNotNull(loaded.getCheckoutSessionId());
        assertNull(loaded.getDeliveryAddress());
    }

    @Test
    void anAgentOrderWithAnAddressKeepsIt() {
        ShopOrder o = agentOrder(address());
        em.persist(o);
        ShopOrder loaded = reload(o);

        assertEquals("张三", loaded.getDeliveryAddress().getRecipient());
        assertEquals("某路 1 号", loaded.getDeliveryAddress().getDetail());
        assertNull(loaded.getDeliveryAddress().getRegion());
    }

    @Test
    void anAgentOrderNeedsItsCheckoutSession() {
        assertThrows(IllegalArgumentException.class, () -> ShopOrder.createAgentOrder(
                UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0, null, null));
    }

    @Test
    void twoAgentOrdersCannotShareOneSession() {
        CheckoutSession s = session();
        Customer c = customer();
        em.persist(ShopOrder.createAgentOrder(UUID.randomUUID().toString(), c, new BigDecimal("1.00"), T0, s.getId(), null));
        ShopOrder second = ShopOrder.createAgentOrder(UUID.randomUUID().toString(), c, new BigDecimal("1.00"), T0, s.getId(), null);
        assertThrows(ConstraintViolationException.class, () -> em.persist(second));
    }

    // ------------------------------------------------------------------ supplying the address once

    @Test
    void theMissingAddressIsSuppliedOnceAndPersisted() {
        ShopOrder o = agentOrder(null);
        em.persist(o);
        o.applyStatus(OrderStatus.PENDING_PAYMENT);
        ShopOrder managed = reload(o);

        managed.supplyDeliveryAddress(new OrderDeliveryAddress("李四", "13700000000", "浙江省杭州市", "文一西路 2 号"));
        ShopOrder loaded = reload(managed);

        assertEquals("李四", loaded.getDeliveryAddress().getRecipient());
        assertEquals("浙江省杭州市", loaded.getDeliveryAddress().getRegion());
        assertThrows(StateConflictException.class, () -> loaded.supplyDeliveryAddress(address()),
                "the address is supplied once and then fixed");
    }

    @Test
    void anIncompleteAddressIsRefusedAndLeavesTheOrderWithoutOne() {
        ShopOrder o = agentOrder(null);
        em.persist(o);
        assertThrows(BizException.class, () -> o.supplyDeliveryAddress(new OrderDeliveryAddress("李四", "13700000000", null, " ")));
        assertThrows(BizException.class, () -> o.supplyDeliveryAddress(new OrderDeliveryAddress("", "13700000000", null, "某路")));
        assertThrows(BizException.class, () -> o.supplyDeliveryAddress(new OrderDeliveryAddress("李四", null, null, "某路")));
        assertThrows(BizException.class, () -> o.supplyDeliveryAddress(new OrderDeliveryAddress("李四", "1", " ", "某路")));
        assertThrows(BizException.class, () -> o.supplyDeliveryAddress(null));
        assertNull(o.getDeliveryAddress());
    }

    @Test
    void noAddressAfterShippingOrEndingAndNotForWebOrders() {
        for (OrderStatus closed : new OrderStatus[]{OrderStatus.SHIPPED, OrderStatus.COMPLETED, OrderStatus.CANCELLED}) {
            ShopOrder o = agentOrder(null);
            o.applyStatus(closed);
            assertThrows(StateConflictException.class, () -> o.supplyDeliveryAddress(address()), closed.name());
        }
        ShopOrder web = ShopOrder.createChallengeC(UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0, address());
        assertThrows(StateConflictException.class, () -> web.supplyDeliveryAddress(address()));
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    void agentAndChallengeCOrdersShareTheLifecycleButHistoricalBDoesNot() {
        ShopOrder a = agentOrder(null);
        ShopOrder c = ShopOrder.createChallengeC(UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0, address());
        ShopOrder b = new ShopOrder(UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0);

        assertTrue(a.isChallengeC());
        assertTrue(c.isChallengeC());
        assertFalse(b.isChallengeC());
        assertTrue(a.isAgent());
        assertFalse(c.isAgent());
        assertFalse(b.isAgent());
    }

    @Test
    void theExpiryScanCoversAgentOrdersButNeverHistoricalB() {
        ShopOrder agentDue = agentOrder(null);
        agentDue.applyStatus(OrderStatus.PENDING_PAYMENT);
        ShopOrder cDue = ShopOrder.createChallengeC(UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0, address());
        cDue.applyStatus(OrderStatus.PENDING_PAYMENT);
        ShopOrder legacyB = new ShopOrder(UUID.randomUUID().toString(), customer(), new BigDecimal("1.00"), T0);
        em.persist(agentDue);
        em.persist(cDue);
        em.persist(legacyB);
        em.flush();
        em.clear();
        Set<OrderStatus> unpaid = Set.of(OrderStatus.PLACED, OrderStatus.PENDING_PAYMENT);

        List<Long> both = orders.findDueUnpaidOrderIds(Set.of(ContractVersion.C, ContractVersion.A), unpaid,
                T0.plusHours(24), PageRequest.of(0, 50));
        assertEquals(Set.of(agentDue.getId(), cDue.getId()), Set.copyOf(both));
        assertFalse(both.contains(legacyB.getId()));

        List<Long> onlyC = orders.findDueUnpaidOrderIds(Set.of(ContractVersion.C), unpaid, T0.plusHours(24), PageRequest.of(0, 50));
        assertEquals(List.of(cDue.getId()), onlyC);
    }
}
