package com.team.shop.repository;

import com.team.shop.domain.AfterSaleResult;
import com.team.shop.domain.AfterSaleStatus;
import com.team.shop.domain.ContractVersion;
import com.team.shop.domain.LogisticsStatus;
import com.team.shop.domain.OrderCancelledBy;
import com.team.shop.domain.OrderStatus;
import com.team.shop.domain.PaymentAttemptStatus;
import com.team.shop.domain.PaymentMethod;
import com.team.shop.domain.PaymentProviderOutcome;
import com.team.shop.domain.RefundSourceType;
import com.team.shop.entity.AfterSaleApplication;
import com.team.shop.entity.AfterSaleAttachment;
import com.team.shop.entity.Category;
import com.team.shop.entity.CheckoutConfirmation;
import com.team.shop.entity.Customer;
import com.team.shop.entity.CustomerAddress;
import com.team.shop.entity.LogisticsCarrier;
import com.team.shop.entity.OrderDeliveryAddress;
import com.team.shop.entity.OrderItem;
import com.team.shop.entity.OrderLogistics;
import com.team.shop.entity.PaymentAttempt;
import com.team.shop.entity.PaymentProviderEvent;
import com.team.shop.entity.PaymentSuccess;
import com.team.shop.entity.Product;
import com.team.shop.entity.RefundRecord;
import com.team.shop.entity.ShopOrder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.math.BigInteger;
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
 * 挑战 C 实体/Repository 在 H2 上的形状检查（映射、转换器、可表达的唯一约束、查询与锁语句能执行）。
 * 生成列唯一键（每客户一个默认、每订单一个 PROCESSING 尝试）、CHECK 与触发器 H2 不支持，只能在真实 MySQL 上验证，
 * 见 scripts/verify_challenge_c_database.py（C-029）。
 */
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oxstore_challenge_c;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ChallengeCRepositoryTest {
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 4, 10, 0);
    private static final BigInteger HUGE = new BigInteger("123456789012345678901234567890");

    @Autowired private EntityManager em;
    @Autowired private ShopOrderRepository orders;
    @Autowired private CustomerAddressRepository addresses;
    @Autowired private PaymentAttemptRepository attempts;
    @Autowired private PaymentProviderEventRepository events;
    @Autowired private PaymentSuccessRepository successes;
    @Autowired private RefundRecordRepository refunds;
    @Autowired private LogisticsCarrierRepository carriers;
    @Autowired private OrderLogisticsRepository logistics;
    @Autowired private AfterSaleApplicationRepository afterSales;
    @Autowired private AfterSaleAttachmentRepository attachments;
    @Autowired private CheckoutConfirmationRepository confirmations;

    private Category leaf;
    private int sequence;

    private Customer customer() {
        Customer c = new Customer("buyer" + (++sequence), "hash", "10000000000", null, T0);
        em.persist(c);
        return c;
    }

    private Product product() {
        if (leaf == null) {
            Category root = new Category("一级", null);
            em.persist(root);
            leaf = new Category("二级", root);
            em.persist(leaf);
        }
        Product p = Product.create("商品" + (++sequence), "", new BigDecimal("19.99"), 5, leaf);
        em.persist(p);
        return p;
    }

    /** 尚未保存的 C 订单（可先加明细再保存，保证明细实例拿到主键）。 */
    private ShopOrder newChallengeCOrder(Customer c, BigDecimal total, LocalDateTime createdAt) {
        ShopOrder order = ShopOrder.createChallengeC(UUID.randomUUID().toString(), c, total, createdAt,
                new OrderDeliveryAddress("张三", "13800000000", null, "某路 1 号"));
        order.applyStatus(OrderStatus.PENDING_PAYMENT);
        return order;
    }

    private ShopOrder challengeCOrder(Customer c, BigDecimal total, LocalDateTime createdAt) {
        return orders.saveAndFlush(newChallengeCOrder(c, total, createdAt));
    }

    private void clear() {
        em.flush();
        em.clear();
    }

    @Test
    void challengeCOrderKeepsDeliverySnapshotAndDueTime() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        clear();

        ShopOrder loaded = orders.findById(order.getId()).orElseThrow();
        assertEquals(ContractVersion.C, loaded.getContractVersion());
        assertTrue(loaded.isChallengeC());
        assertEquals(OrderStatus.PENDING_PAYMENT, loaded.getStatus());
        assertEquals("张三", loaded.getDeliveryAddress().getRecipient());
        assertNull(loaded.getDeliveryAddress().getRegion());
        assertEquals(T0.plusHours(24), loaded.dueAt());
        assertNull(loaded.getPaidAt());
    }

    @Test
    void legacyConstructorStillCreatesContractBWithoutAddress() {
        Customer c = customer();
        ShopOrder order = orders.saveAndFlush(new ShopOrder(UUID.randomUUID().toString(), c, new BigDecimal("1.00"), T0));
        clear();
        ShopOrder loaded = orders.findById(order.getId()).orElseThrow();
        assertEquals(ContractVersion.B, loaded.getContractVersion());
        assertNull(loaded.getDeliveryAddress());
        assertEquals(OrderStatus.PLACED, loaded.getStatus());
    }

    @Test
    void systemCancellationAndPaymentTimeArePersisted() {
        Customer c = customer();
        ShopOrder expired = challengeCOrder(c, new BigDecimal("3.00"), T0);
        expired.markCancelled(OrderCancelledBy.SYSTEM, null, T0.plusHours(24));
        orders.saveAndFlush(expired);
        ShopOrder paid = challengeCOrder(c, new BigDecimal("4.00"), T0);
        paid.recordPaidAt(T0.plusHours(1));
        paid.applyStatus(OrderStatus.PAID);
        orders.saveAndFlush(paid);
        clear();

        assertEquals(OrderCancelledBy.SYSTEM, orders.findById(expired.getId()).orElseThrow().getCancelledBy());
        ShopOrder loadedPaid = orders.findById(paid.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID, loadedPaid.getStatus());
        assertEquals(T0.plusHours(1), loadedPaid.getPaidAt());
    }

    @Test
    void dueScanReturnsOnlyUnpaidChallengeCOrdersOldEnough() {
        Customer c = customer();
        ShopOrder due = challengeCOrder(c, new BigDecimal("1.00"), T0);
        ShopOrder fresh = challengeCOrder(c, new BigDecimal("1.00"), T0.plusHours(25)); // 晚于 cutoff：尚未到期
        ShopOrder paid = challengeCOrder(c, new BigDecimal("1.00"), T0);
        paid.applyStatus(OrderStatus.PAID);
        orders.saveAndFlush(paid);
        orders.saveAndFlush(new ShopOrder(UUID.randomUUID().toString(), c, new BigDecimal("1.00"), T0)); // contract B
        clear();

        List<Long> ids = orders.findDueUnpaidOrderIds(Set.of(ContractVersion.C),
                Set.of(OrderStatus.PLACED, OrderStatus.PENDING_PAYMENT), T0.plusHours(24), PageRequest.of(0, 50));
        assertEquals(List.of(due.getId()), ids);
        assertFalse(ids.contains(fresh.getId()));
    }

    @Test
    void addressBookReadsOwnerAddressesAndLocksSingleRow() {
        Customer a = customer();
        Customer b = customer();
        CustomerAddress first = addresses.saveAndFlush(new CustomerAddress(a, "张三", "13800000000", "浙江省杭州市", "路 1 号", true, T0));
        CustomerAddress second = addresses.saveAndFlush(new CustomerAddress(a, "李四", "13900000000", null, "路 2 号", false, T0));
        CustomerAddress foreign = addresses.saveAndFlush(new CustomerAddress(b, "王五", "13700000000", null, "路 3 号", true, T0));
        clear();

        assertEquals(List.of(first.getId(), second.getId()),
                addresses.findByCustomerIdOrderByIdAsc(a.getId()).stream().map(CustomerAddress::getId).toList());
        assertEquals(2, addresses.findAllByCustomerIdForUpdate(a.getId()).size());
        assertTrue(addresses.findByIdAndCustomerIdForUpdate(first.getId(), a.getId()).isPresent());
        assertTrue(addresses.findByIdAndCustomerIdForUpdate(foreign.getId(), a.getId()).isEmpty(), "他人地址不可见");
        assertEquals(first.getId(), addresses.findDefaultByCustomerIdForUpdate(a.getId()).orElseThrow().getId());
    }

    @Test
    void clearDefaultThenSetNewDefaultSwitchesInOneTransaction() {
        Customer c = customer();
        CustomerAddress old = addresses.saveAndFlush(new CustomerAddress(c, "张三", "1", null, "旧", true, T0));
        CustomerAddress next = addresses.saveAndFlush(new CustomerAddress(c, "李四", "2", null, "新", false, T0));
        clear();

        assertEquals(1, addresses.clearDefault(c.getId(), T0.plusMinutes(1)));
        CustomerAddress target = addresses.findByIdAndCustomerIdForUpdate(next.getId(), c.getId()).orElseThrow();
        target.markDefault(true, T0.plusMinutes(1));
        addresses.saveAndFlush(target);
        clear();

        assertFalse(addresses.findById(old.getId()).orElseThrow().isDefaultAddress());
        assertTrue(addresses.findById(next.getId()).orElseThrow().isDefaultAddress());
    }

    @Test
    void deletingAnAddressLeavesTheOrderDeliverySnapshot() {
        Customer c = customer();
        CustomerAddress address = addresses.saveAndFlush(new CustomerAddress(c, "张三", "13800000000", "浙江", "某路", true, T0));
        ShopOrder order = ShopOrder.createChallengeC(UUID.randomUUID().toString(), c, new BigDecimal("1.00"), T0,
                OrderDeliveryAddress.copyOf(address));
        order.applyStatus(OrderStatus.PENDING_PAYMENT);
        orders.saveAndFlush(order);
        addresses.delete(address);
        clear();
        ShopOrder loaded = orders.findById(order.getId()).orElseThrow();
        assertEquals("某路", loaded.getDeliveryAddress().getDetail());
        assertEquals("浙江", loaded.getDeliveryAddress().getRegion());
    }

    @Test
    void paymentAttemptRequestKeyIsUniquePerOrderAndReplayable() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        String key = UUID.randomUUID().toString();
        String hash = "a".repeat(64);
        PaymentAttempt attempt = attempts.saveAndFlush(new PaymentAttempt(order, PaymentMethod.ALIPAY, key, hash, T0));
        assertThrows(DataIntegrityViolationException.class,
                () -> attempts.saveAndFlush(new PaymentAttempt(order, PaymentMethod.WECHAT, key, hash, T0)));
        em.clear();

        PaymentAttempt replay = attempts.findByOrderIdAndRequestKey(order.getId(), key).orElseThrow();
        assertEquals(attempt.getId(), replay.getId());
        assertEquals(PaymentAttemptStatus.PROCESSING, replay.getStatus());
        assertEquals(attempt.getId(), attempts.findProcessingByOrderIdForUpdate(order.getId()).orElseThrow().getId());
    }

    @Test
    void finishedAttemptIsNoLongerProcessingAndOrderKeepsActivePointer() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        PaymentAttempt attempt = attempts.saveAndFlush(
                new PaymentAttempt(order, PaymentMethod.BANK_CARD, UUID.randomUUID().toString(), "b".repeat(64), T0));
        order.bindActivePaymentAttempt(attempt.getId());
        orders.saveAndFlush(order);
        attempt.recordProviderResult(PaymentProviderOutcome.SUCCESS, T0.plusMinutes(1));
        attempt.finish(PaymentAttemptStatus.SUCCEEDED, T0.plusMinutes(1));
        attempts.saveAndFlush(attempt);
        clear();

        assertTrue(attempts.findProcessingByOrderIdForUpdate(order.getId()).isEmpty());
        assertEquals(attempt.getId(), orders.findById(order.getId()).orElseThrow().getActivePaymentAttemptId());
        assertEquals(PaymentProviderOutcome.SUCCESS, attempts.findById(attempt.getId()).orElseThrow().getProviderResult());
    }

    @Test
    void providerEventIsUniquePerAttemptKeyAndReplayedUntilProcessed() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        PaymentAttempt attempt = attempts.saveAndFlush(
                new PaymentAttempt(order, PaymentMethod.ALIPAY, UUID.randomUUID().toString(), "c".repeat(64), T0));
        String eventKey = UUID.randomUUID().toString();
        PaymentProviderEvent event = events.saveAndFlush(
                new PaymentProviderEvent(attempt, eventKey, PaymentProviderOutcome.SUCCESS, T0.plusSeconds(5)));
        assertThrows(DataIntegrityViolationException.class, () -> events.saveAndFlush(
                new PaymentProviderEvent(attempt, eventKey, PaymentProviderOutcome.SUCCESS, T0.plusSeconds(6))));
        em.clear();

        assertEquals(List.of(event.getId()), events.findUnprocessedIds(PageRequest.of(0, 10)));
        PaymentProviderEvent loaded = events.findByAttemptIdAndEventKey(attempt.getId(), eventKey).orElseThrow();
        loaded.markIgnored("VOIDED", T0.plusSeconds(9));
        events.saveAndFlush(loaded);
        clear();
        assertTrue(events.findUnprocessedIds(PageRequest.of(0, 10)).isEmpty());
        assertEquals("VOIDED", events.findById(event.getId()).orElseThrow().getIgnoreReason());
    }

    @Test
    void paymentSuccessIsOncePerOrderAndAttempt() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("123456789012345678901234567890.50"), T0);
        PaymentAttempt attempt = attempts.saveAndFlush(
                new PaymentAttempt(order, PaymentMethod.CREDIT_CARD, UUID.randomUUID().toString(), "d".repeat(64), T0));
        PaymentSuccess success = successes.saveAndFlush(new PaymentSuccess(order, attempt, T0.plusMinutes(2)));
        PaymentAttempt other = attempts.saveAndFlush(
                new PaymentAttempt(order, PaymentMethod.WECHAT, UUID.randomUUID().toString(), "e".repeat(64), T0));
        assertThrows(DataIntegrityViolationException.class,
                () -> successes.saveAndFlush(new PaymentSuccess(order, other, T0.plusMinutes(3))));
        em.clear();

        PaymentSuccess loaded = successes.findByOrderId(order.getId()).orElseThrow();
        assertEquals(success.getId(), loaded.getId());
        assertEquals(PaymentMethod.CREDIT_CARD, loaded.getMethod());
        assertEquals(0, new BigDecimal("123456789012345678901234567890.50").compareTo(loaded.getAmount()));
        assertTrue(successes.existsByOrderId(order.getId()));
    }

    @Test
    void refundIsUniquePerSourceAndKeepsExactMoney() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        refunds.saveAndFlush(new RefundRecord(RefundSourceType.CANCELLATION, order.getId(), order, new BigDecimal("10.00"), T0));
        refunds.saveAndFlush(new RefundRecord(RefundSourceType.AFTER_SALE, 77L, order,
                new BigDecimal("19.99").multiply(new BigDecimal(HUGE)), T0));
        assertThrows(DataIntegrityViolationException.class, () -> refunds.saveAndFlush(
                new RefundRecord(RefundSourceType.CANCELLATION, order.getId(), order, new BigDecimal("10.00"), T0)));
        em.clear(); // 违反唯一键后会话已不可再 flush

        assertEquals(2, refunds.findByOrderIdOrderByIdAsc(order.getId()).size());
        RefundRecord big = refunds.findBySourceTypeAndSourceId(RefundSourceType.AFTER_SALE, 77L).orElseThrow();
        assertEquals(0, new BigDecimal("19.99").multiply(new BigDecimal(HUGE)).compareTo(big.getAmount()));
    }

    @Test
    void logisticsIsOneRowPerOrderWithCarrierDictionary() {
        em.createNativeQuery("insert into logistics_carrier(code, name, sort_order) values ('ZZ', '测试快递', 90), ('AA', '甲快递', 10)")
                .executeUpdate();
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("1.00"), T0);
        LogisticsCarrier carrier = carriers.findById("ZZ").orElseThrow();
        OrderLogistics row = logistics.saveAndFlush(new OrderLogistics(order, carrier, "SF0001", T0));
        assertThrows(DataIntegrityViolationException.class,
                () -> logistics.saveAndFlush(new OrderLogistics(order, carrier, "SF0002", T0)));
        em.clear();

        assertEquals(List.of("AA", "ZZ"), carriers.findAllByOrderBySortOrderAscCodeAsc().stream().map(LogisticsCarrier::getCode).toList());
        OrderLogistics loaded = logistics.findByOrderIdWithCarrier(order.getId()).orElseThrow();
        assertEquals("测试快递", loaded.getCarrier().getName());
        assertNull(loaded.getStatus(), "初始无跟踪信息");
        assertEquals(List.of(row.getId()), logistics.findUndeliveredIds(LogisticsStatus.DELIVERED, PageRequest.of(0, 10)));

        OrderLogistics locked = logistics.findByOrderIdForUpdate(order.getId()).orElseThrow();
        locked.correctTrackingNo("SF9999", T0.plusMinutes(1));
        locked.advanceTo(LogisticsStatus.DELIVERED, T0.plusHours(2), T0.plusHours(2));
        logistics.saveAndFlush(locked);
        em.clear();
        assertEquals("SF9999", logistics.findById(row.getId()).orElseThrow().getTrackingNo());
        assertTrue(logistics.findUndeliveredIds(LogisticsStatus.DELIVERED, PageRequest.of(0, 10)).isEmpty());
    }

    @Test
    void afterSaleIsOncePerItemForLifeAndKeepsHugeQuantity() {
        Customer c = customer();
        Product p = product();
        ShopOrder order = newChallengeCOrder(c, new BigDecimal("30.00"), T0);
        OrderItem item = order.addItem(p, p.getName(), new BigDecimal("10.00"), HUGE, new BigDecimal("30.00"));
        orders.saveAndFlush(order);
        AfterSaleApplication application = afterSales.saveAndFlush(
                new AfterSaleApplication(item, c, HUGE, "坏了", null, T0.plusDays(1)));
        assertThrows(DataIntegrityViolationException.class, () -> afterSales.saveAndFlush(
                new AfterSaleApplication(item, c, BigInteger.ONE, "又坏了", "重复", T0.plusDays(1))));
        em.clear();

        AfterSaleApplication loaded = afterSales.findByOrderItemId(item.getId()).orElseThrow();
        assertEquals(application.getId(), loaded.getId());
        assertEquals(HUGE, loaded.getQuantity());
        assertEquals(AfterSaleStatus.PENDING, loaded.getStatus());
        assertNull(loaded.getDescription());
        assertTrue(afterSales.existsByOrderId(order.getId()));
        assertEquals(1, afterSales.findByOrderIdIn(List.of(order.getId())).size());
        assertEquals(1, afterSales.findAllForAdmin(PageRequest.of(0, 10)).getTotalElements());
        assertTrue(afterSales.findByIdAndCustomerId(application.getId(), customer().getId()).isEmpty(), "他人不可读");

        AfterSaleApplication locked = afterSales.findByIdForUpdate(application.getId()).orElseThrow();
        locked.registerResult(AfterSaleResult.EXCHANGE, T0.plusDays(2));
        afterSales.saveAndFlush(locked);
        em.clear();
        AfterSaleApplication done = afterSales.findById(application.getId()).orElseThrow();
        assertEquals(AfterSaleStatus.PROCESSED, done.getStatus());
        assertEquals(AfterSaleResult.EXCHANGE, done.getResult());
    }

    @Test
    void attachmentsStayUnboundUntilSubmissionAndOrphansAreListed() {
        Customer c = customer();
        Product p = product();
        ShopOrder order = newChallengeCOrder(c, new BigDecimal("10.00"), T0);
        OrderItem item = order.addItem(p, p.getName(), new BigDecimal("10.00"), BigInteger.ONE, new BigDecimal("10.00"));
        orders.saveAndFlush(order);
        AfterSaleAttachment bound = attachments.saveAndFlush(
                new AfterSaleAttachment(c, UUID.randomUUID().toString(), "a.heic", "image/heic", 6_000_000L, T0));
        AfterSaleAttachment orphan = attachments.saveAndFlush(
                new AfterSaleAttachment(c, UUID.randomUUID().toString(), "b.bin", null, null, T0));
        assertThrows(DataIntegrityViolationException.class, () -> attachments.saveAndFlush(
                new AfterSaleAttachment(c, bound.getStorageKey(), "dup", null, null, T0)));
        em.clear();

        List<AfterSaleAttachment> locked = attachments.findAllByIdInForUpdate(List.of(orphan.getId(), bound.getId()));
        assertEquals(List.of(bound.getId(), orphan.getId()), locked.stream().map(AfterSaleAttachment::getId).toList());
        assertTrue(locked.stream().noneMatch(AfterSaleAttachment::isBound));

        AfterSaleApplication application = afterSales.saveAndFlush(new AfterSaleApplication(
                em.find(OrderItem.class, item.getId()), em.find(Customer.class, c.getId()), BigInteger.ONE, "t", null, T0));
        AfterSaleAttachment lockedBound = attachments.findAllByIdInForUpdate(List.of(bound.getId())).get(0);
        lockedBound.bindTo(application);
        attachments.saveAndFlush(lockedBound);
        em.clear();

        assertEquals(List.of(orphan.getId()), attachments.findOrphanIdsUploadedBefore(T0.plusHours(1), PageRequest.of(0, 10)));
        assertTrue(attachments.findOrphanIdsUploadedBefore(T0, PageRequest.of(0, 10)).isEmpty());
        assertEquals(1, attachments.findByApplicationIdOrderByIdAsc(application.getId()).size());
        assertNotNull(attachments.findByIdWithApplication(bound.getId()).orElseThrow().getApplication());
    }

    @Test
    void confirmationConsumedMarkerIsUniquePerOrder() {
        Customer c = customer();
        ShopOrder order = challengeCOrder(c, new BigDecimal("10.00"), T0);
        CheckoutConfirmation first = confirmations.saveAndFlush(
                new CheckoutConfirmation(UUID.randomUUID().toString(), c, new BigDecimal("10.00"), "f".repeat(64), T0));
        CheckoutConfirmation second = confirmations.saveAndFlush(
                new CheckoutConfirmation(UUID.randomUUID().toString(), c, new BigDecimal("10.00"), "0".repeat(64), T0));
        assertFalse(first.isConsumed());

        first.markConsumed(order, T0.plusSeconds(30));
        confirmations.saveAndFlush(first);
        second.markConsumed(order, T0.plusSeconds(31));
        assertThrows(DataIntegrityViolationException.class, () -> confirmations.saveAndFlush(second));
        em.clear();

        CheckoutConfirmation loaded = confirmations.findByTokenForUpdate(first.getToken()).orElseThrow();
        assertTrue(loaded.isConsumed());
        assertEquals(order.getId(), loaded.getConsumedOrder().getId());
    }
}
