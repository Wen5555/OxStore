package com.team.shop.entity;

import com.team.shop.domain.PaymentProviderOutcome;
import com.team.shop.domain.ProviderEventResult;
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
 * 模拟支付提供方事件（C-000 §5.3）。先持久化事件，再由 acceptPaymentResult 在订单事务里接受：
 * processed_at 为空表示本地尚未确认，后台/重启后重放；(attempt_id, event_key) 唯一，重复事件只处理一次。
 * 事件本身不等于订单已支付；VOIDED、已取消或已到期的订单收到迟到事件时只标记 IGNORED 及原因。
 */
@Entity
@Table(name = "payment_provider_event", uniqueConstraints = {
        @UniqueConstraint(name = "uk_provider_event_key", columnNames = {"attempt_id", "event_key"})})
public class PaymentProviderEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false, updatable = false)
    private PaymentAttempt attempt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @Column(name = "event_key", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String eventKey;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 20)
    private PaymentProviderOutcome outcome;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "process_result", length = 20)
    private ProviderEventResult processResult;

    @Column(name = "ignore_reason", length = 40)
    private String ignoreReason;

    protected PaymentProviderEvent() {
    }

    public PaymentProviderEvent(PaymentAttempt attempt, String eventKey, PaymentProviderOutcome outcome,
                                LocalDateTime occurredAt) {
        this.attempt = attempt;
        this.order = attempt.getOrder();
        this.eventKey = eventKey;
        this.outcome = outcome;
        this.occurredAt = occurredAt;
    }

    public void markApplied(LocalDateTime at) {
        this.processedAt = at;
        this.processResult = ProviderEventResult.APPLIED;
        this.ignoreReason = null;
    }

    public void markIgnored(String reason, LocalDateTime at) {
        this.processedAt = at;
        this.processResult = ProviderEventResult.IGNORED;
        this.ignoreReason = reason;
    }

    public boolean isProcessed() { return processedAt != null; }

    public Long getId() { return id; }
    public PaymentAttempt getAttempt() { return attempt; }
    public ShopOrder getOrder() { return order; }
    public String getEventKey() { return eventKey; }
    public PaymentProviderOutcome getOutcome() { return outcome; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public LocalDateTime getProcessedAt() { return processedAt; }
    public ProviderEventResult getProcessResult() { return processResult; }
    public String getIgnoreReason() { return ignoreReason; }
}
