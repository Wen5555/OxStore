package com.team.shop.entity;

import com.team.shop.domain.RefundSourceType;
import com.team.shop.domain.RefundStatus;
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
 * 退款记账（不调用真实资金通道）。(source_type, source_id) 唯一：每次整单取消、每个售后申请至多一笔退款，
 * 重复提交由唯一键拦截而不是二次记账。整单取消时 source_id 为订单 ID，金额必须等于订单总额；
 * 售后退款的金额由 R1 按订单明细快照单价 × 申请数量精确计算（BigDecimal），不接受客户端金额。
 * 记录写入后不可修改、不可删除（数据库触发器）。
 */
@Entity
@Table(name = "refund_record", uniqueConstraints = {
        @UniqueConstraint(name = "uk_refund_source", columnNames = {"source_type", "source_id"})})
public class RefundRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "source_type", nullable = false, updatable = false, length = 20)
    private RefundSourceType sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @Convert(converter = MoneyStringConverter.class)
    @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private BigDecimal amount;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 20)
    private RefundStatus status = RefundStatus.REFUNDED;

    @Column(name = "refunded_at", nullable = false, updatable = false)
    private LocalDateTime refundedAt;

    protected RefundRecord() {
    }

    public RefundRecord(RefundSourceType sourceType, Long sourceId, ShopOrder order, BigDecimal amount,
                        LocalDateTime refundedAt) {
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.order = order;
        this.amount = amount;
        this.refundedAt = refundedAt;
    }

    public Long getId() { return id; }
    public RefundSourceType getSourceType() { return sourceType; }
    public Long getSourceId() { return sourceId; }
    public ShopOrder getOrder() { return order; }
    public BigDecimal getAmount() { return amount; }
    public RefundStatus getStatus() { return status; }
    public LocalDateTime getRefundedAt() { return refundedAt; }
}
