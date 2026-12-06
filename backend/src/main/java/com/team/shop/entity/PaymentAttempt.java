package com.team.shop.entity;

import com.team.shop.domain.PaymentAttemptStatus;
import com.team.shop.domain.PaymentMethod;
import com.team.shop.domain.PaymentProviderOutcome;
import jakarta.persistence.Column;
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

import java.time.LocalDateTime;

/**
 * 支付尝试（C-001）。同一订单：(order_id, request_key) 唯一，同键同体返回原尝试、同键异体拒绝（41013，
 * 靠 request_hash 区分）；同一时刻至多一个 PROCESSING（生成列 processing_order_id 唯一键兜底）。
 * 状态流转（PROCESSING → SUCCEEDED/FAILED/VOIDED）由 R1 的支付服务在订单锁内判定，这里只持久化形状。
 */
@Entity
@Table(name = "payment_attempt", uniqueConstraints = {
        @UniqueConstraint(name = "uk_payment_attempt_request", columnNames = {"order_id", "request_key"})})
public class PaymentAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 20)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private PaymentAttemptStatus status;

    @Column(name = "request_key", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String requestKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64, columnDefinition = "CHAR(64)")
    private String requestHash;

    /** 提供方给出的结果，仅记录一次（数据库触发器保证）；VOIDED 的尝试迟到的结果也可记录，但不会落账。 */
    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "provider_result", length = 20)
    private PaymentProviderOutcome providerResult;

    @Column(name = "provider_result_at")
    private LocalDateTime providerResultAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    protected PaymentAttempt() {
    }

    /** 新尝试固定为 PROCESSING。 */
    public PaymentAttempt(ShopOrder order, PaymentMethod method, String requestKey, String requestHash,
                          LocalDateTime createdAt) {
        this.order = order;
        this.method = method;
        this.requestKey = requestKey;
        this.requestHash = requestHash;
        this.createdAt = createdAt;
        this.status = PaymentAttemptStatus.PROCESSING;
    }

    /** 结束尝试（成功/失败/作废）；必须同时给出结束时间。 */
    public void finish(PaymentAttemptStatus terminal, LocalDateTime at) {
        if (terminal == PaymentAttemptStatus.PROCESSING) {
            throw new IllegalArgumentException("finish 需要终态");
        }
        this.status = terminal;
        this.finishedAt = at;
    }

    public void recordProviderResult(PaymentProviderOutcome outcome, LocalDateTime at) {
        this.providerResult = outcome;
        this.providerResultAt = at;
    }

    public Long getId() { return id; }
    public ShopOrder getOrder() { return order; }
    public PaymentMethod getMethod() { return method; }
    public PaymentAttemptStatus getStatus() { return status; }
    public String getRequestKey() { return requestKey; }
    public String getRequestHash() { return requestHash; }
    public PaymentProviderOutcome getProviderResult() { return providerResult; }
    public LocalDateTime getProviderResultAt() { return providerResultAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
}
