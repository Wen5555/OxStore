package com.team.shop.entity;

import com.team.shop.domain.ContractVersion;
import com.team.shop.domain.OrderCancelledBy;
import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.converter.MoneyStringConverter;
import com.team.shop.exception.BizException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 挑战 B 订单主表。订单号、归属、总额、创建时间不可变；明细见 {@link OrderItem}（快照只读）。
 * 状态合法性由订单状态机判定（B-013/B-014），这里只负责持久化形状；数据库 CHECK 与触发器
 * 同样拒绝取消元数据不成对、终态再变化。
 */
@Entity
@Table(name = "shop_order", uniqueConstraints = {
        @UniqueConstraint(name = "uk_shop_order_no", columnNames = "order_no"),
        @UniqueConstraint(name = "uk_shop_order_checkout_session", columnNames = "checkout_session_id")})
public class ShopOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** UUID，不可变，与旧意向 ID 不共用空间 */
    @Column(name = "order_no", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String orderNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Convert(converter = MoneyStringConverter.class)
    @Column(name = "total_amount", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private BigDecimal totalAmount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "cancelled_by", length = 20)
    private OrderCancelledBy cancelledBy;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    /** 仅用于状态并发控制；任何商品更新都不得据此重算历史快照 */
    @Version
    @Column(nullable = false)
    private long version;

    /** 契约版本：B 为迁移前历史订单（只读），C 为挑战 C 起新建的 Web 订单，A 为 Agent 结算订单；创建后不可改（触发器兜底） */
    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "contract_version", nullable = false, updatable = false, length = 1, columnDefinition = "CHAR(1)")
    private ContractVersion contractVersion = ContractVersion.B;

    /** 支付成功被本地订单事务接受的时间；只能从空变为有值，已付订单取消后仍保留 */
    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    /** 当前有效支付尝试；必须属于本订单（触发器校验），付款后不可再改 */
    @Column(name = "active_payment_attempt_id")
    private Long activePaymentAttemptId;

    /** 固化的收货地址；C 订单必有，B 订单为 null，A 订单可为 null（发货前补一次） */
    @Embedded
    private OrderDeliveryAddress deliveryAddress;

    /** The Agent+ checkout session this order was created from (V11); null for every Web order. Unique, set once. */
    @Column(name = "checkout_session_id", updatable = false)
    private Long checkoutSessionId;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("id ASC")
    private List<OrderItem> items = new ArrayList<>();

    protected ShopOrder() {
    }

    /**
     * 创建<b>契约 B</b>（历史）订单，仅供尚未切换到挑战 C 的旧下单路径和夹具使用：无收货地址、永不进入待支付。
     * 挑战 C 的结算必须改用 {@link #createChallengeC}，不得继续调用本构造器。
     */
    public ShopOrder(String orderNo, Customer customer, BigDecimal totalAmount, LocalDateTime createdAt) {
        this.orderNo = orderNo;
        this.customer = customer;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
        this.status = OrderStatus.PLACED;
        this.contractVersion = ContractVersion.B;
    }

    /**
     * 创建挑战 C 订单：PLACED + 固化地址，调用方在同一建单事务内立即 {@link #applyStatus 转 PENDING_PAYMENT}。
     * 应用新建订单一律写 C；dueAt = createdAt + 24 小时，不单独存储。
     */
    public static ShopOrder createChallengeC(String orderNo, Customer customer, BigDecimal totalAmount,
                                             LocalDateTime createdAt, OrderDeliveryAddress deliveryAddress) {
        ShopOrder order = new ShopOrder(orderNo, customer, totalAmount, createdAt);
        order.contractVersion = ContractVersion.C;
        order.deliveryAddress = deliveryAddress;
        return order;
    }

    /**
     * 创建 <b>Agent 订单</b>（契约 A，V12）：由唯一的结算会话生成，生命周期同挑战 C。收货地址可以为 null
     * （下单时平台没给地址），之后用 {@link #supplyDeliveryAddress} 补一次；发货前必须补齐。
     * 与 {@link #createChallengeC} 一样，调用方在同一建单事务内立即转 PENDING_PAYMENT。
     */
    public static ShopOrder createAgentOrder(String orderNo, Customer customer, BigDecimal totalAmount,
                                             LocalDateTime createdAt, Long checkoutSessionId,
                                             OrderDeliveryAddress deliveryAddress) {
        if (checkoutSessionId == null) throw new IllegalArgumentException("an Agent order needs its checkout session");
        ShopOrder order = new ShopOrder(orderNo, customer, totalAmount, createdAt);
        order.contractVersion = ContractVersion.A;
        order.checkoutSessionId = checkoutSessionId;
        order.deliveryAddress = deliveryAddress;
        return order;
    }

    /**
     * 给没有地址的 Agent 订单补一次完整地址（收件人、电话、详细地址必填，省市区可空）。订单已发货、完成、取消，
     * 或已经有地址时拒绝；数据库触发器与 CHECK 同样拒绝。调用方应先锁订单行（与发货同一把锁）。
     */
    public void supplyDeliveryAddress(OrderDeliveryAddress address) {
        if (contractVersion != ContractVersion.A) {
            throw new com.team.shop.exception.StateConflictException("只有 Agent 订单可以补充收货地址");
        }
        if (deliveryAddress != null) {
            throw new com.team.shop.exception.StateConflictException("收货地址已提交，不可修改");
        }
        if (status == OrderStatus.SHIPPED || status == OrderStatus.COMPLETED || status == OrderStatus.CANCELLED) {
            throw new com.team.shop.exception.StateConflictException("订单已发货、完成或取消，不能再补充收货地址");
        }
        if (address == null || isBlank(address.getRecipient()) || isBlank(address.getPhone()) || isBlank(address.getDetail())
                || (address.getRegion() != null && address.getRegion().isBlank())) {
            throw new BizException("请填写完整的收货地址（收件人、电话、详细地址）。");
        }
        this.deliveryAddress = address;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 追加一条不可变明细快照；同单同商品只能有一条（数据库唯一约束兜底）。 */
    public OrderItem addItem(Product product, String productName, BigDecimal unitPrice,
                             BigInteger quantity, BigDecimal lineAmount) {
        OrderItem item = new OrderItem(this, product, productName, unitPrice, quantity, lineAmount);
        items.add(item);
        return item;
    }

    /** 持久化状态变更；是否合法由订单状态机先行判定。 */
    public void applyStatus(OrderStatus next) {
        this.status = next;
    }

    /** 记录取消元数据并置为 CANCELLED；是否允许取消由 B-014 判定。 */
    public void markCancelled(OrderCancelledBy by, String reason, LocalDateTime at) {
        this.status = OrderStatus.CANCELLED;
        this.cancelledBy = by;
        this.cancelledAt = at;
        this.cancelReason = reason;
    }

    /** 记录当前有效支付尝试（新发起/切换渠道时）；付款后数据库拒绝再改。 */
    public void bindActivePaymentAttempt(Long attemptId) {
        this.activePaymentAttemptId = attemptId;
    }

    /** 记录支付成功时间；是否在 24 小时窗口内由 acceptPaymentResult 判定，数据库 CHECK 兜底。 */
    public void recordPaidAt(LocalDateTime paidAt) {
        this.paidAt = paidAt;
    }

    /** 未付订单的到期时间 = 建单时间 + 24 小时（PLACED 与 PENDING_PAYMENT 共用一次 createdAt）。 */
    public LocalDateTime dueAt() {
        return createdAt.plusHours(24);
    }

    /** 是否走挑战 C 的订单生命周期：C 与 Agent 的 A 都是，只有迁移前的历史 B 订单不是（只读）。 */
    public boolean isChallengeC() { return contractVersion != ContractVersion.B; }

    public boolean isAgent() { return contractVersion == ContractVersion.A; }

    public Long getId() { return id; }

    public Long getCheckoutSessionId() { return checkoutSessionId; }

    /** Link a not-yet-saved order to its checkout session; the link is written once and never changes. */
    public void linkCheckoutSession(Long sessionId) {
        if (id != null || checkoutSessionId != null) {
            throw new IllegalStateException("the checkout session of an order is set once, before it is saved");
        }
        if (sessionId == null) throw new IllegalArgumentException("sessionId");
        this.checkoutSessionId = sessionId;
    }
    public String getOrderNo() { return orderNo; }
    public Customer getCustomer() { return customer; }
    public OrderStatus getStatus() { return status; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public OrderCancelledBy getCancelledBy() { return cancelledBy; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public long getVersion() { return version; }
    public ContractVersion getContractVersion() { return contractVersion; }
    public LocalDateTime getPaidAt() { return paidAt; }
    public Long getActivePaymentAttemptId() { return activePaymentAttemptId; }
    public OrderDeliveryAddress getDeliveryAddress() { return deliveryAddress; }
    public List<OrderItem> getItems() { return items; }
}
