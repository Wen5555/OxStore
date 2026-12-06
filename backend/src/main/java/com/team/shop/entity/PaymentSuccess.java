package com.team.shop.entity;

import com.team.shop.domain.PaymentMethod;
import com.team.shop.entity.converter.MoneyStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 已被本地订单事务接受的支付成功（只代表订单已付，不代表提供方通知本身）。order_id 唯一：一个订单至多付一次；
 * attempt_id 唯一：一次尝试至多成功一次。全列不可更新，数据库触发器拒绝修改和删除，并要求金额等于订单总额、
 * 尝试属于该订单且渠道一致、付款时间在建单后 24 小时内。
 */
@Entity
@Table(name = "payment_success", uniqueConstraints = {
        @UniqueConstraint(name = "uk_payment_success_order", columnNames = "order_id"),
        @UniqueConstraint(name = "uk_payment_success_attempt", columnNames = "attempt_id")})
public class PaymentSuccess {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false, updatable = false)
    private PaymentAttempt attempt;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 20)
    private PaymentMethod method;

    @Convert(converter = MoneyStringConverter.class)
    @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private BigDecimal amount;

    @Column(name = "paid_at", nullable = false, updatable = false)
    private LocalDateTime paidAt;

    protected PaymentSuccess() {
    }

    /** 金额、渠道取自订单与尝试，调用方不传客户端金额或付款时间。 */
    public PaymentSuccess(ShopOrder order, PaymentAttempt attempt, LocalDateTime paidAt) {
        this.order = order;
        this.attempt = attempt;
        this.method = attempt.getMethod();
        this.amount = order.getTotalAmount();
        this.paidAt = paidAt;
    }

    public Long getId() { return id; }
    public ShopOrder getOrder() { return order; }
    public PaymentAttempt getAttempt() { return attempt; }
    public PaymentMethod getMethod() { return method; }
    public BigDecimal getAmount() { return amount; }
    public LocalDateTime getPaidAt() { return paidAt; }
}
