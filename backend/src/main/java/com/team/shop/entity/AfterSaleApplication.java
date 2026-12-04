package com.team.shop.entity;

import com.team.shop.domain.AfterSaleResult;
import com.team.shop.domain.AfterSaleStatus;
import com.team.shop.entity.converter.BigIntegerStringConverter;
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

import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 售后申请（C-003）。order_item_id 唯一且终身保留：数据库触发器禁止删除记录，因此不能“删了再申请”；
 * 申请内容提交后不可修改，不提供撤回/草稿；结果只登记一次（触发器拒绝改写）。申请数量以字符串落库，
 * 不得超过明细购买数量（触发器按十进制字符串精确比较，任意位数都成立）。订单主状态不因售后改变。
 * 订单资格（窗口、取消互斥）与退款金额由 R1/R4 服务在订单锁内判定。
 */
@Entity
@Table(name = "after_sale_application", uniqueConstraints = {
        @UniqueConstraint(name = "uk_after_sale_item", columnNames = "order_item_id")})
public class AfterSaleApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_item_id", nullable = false, updatable = false)
    private OrderItem orderItem;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @Convert(converter = BigIntegerStringConverter.class)
    @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private BigInteger quantity;

    @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String title;

    @Column(updatable = false, columnDefinition = "LONGTEXT")
    private String description;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private AfterSaleStatus status = AfterSaleStatus.PENDING;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private LocalDateTime submittedAt;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private AfterSaleResult result;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    protected AfterSaleApplication() {
    }

    public AfterSaleApplication(OrderItem orderItem, Customer customer, BigInteger quantity, String title,
                                String description, LocalDateTime submittedAt) {
        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException("售后数量必须为正整数");
        }
        this.orderItem = orderItem;
        this.order = orderItem.getOrder();
        this.customer = customer;
        this.quantity = quantity;
        this.title = title;
        this.description = description;
        this.submittedAt = submittedAt;
    }

    /** 登记结果并置为 PROCESSED；只能登记一次（重复登记由服务先拒绝，触发器兜底）。 */
    public void registerResult(AfterSaleResult result, LocalDateTime at) {
        this.result = result;
        this.status = AfterSaleStatus.PROCESSED;
        this.processedAt = at;
    }

    public Long getId() { return id; }
    public OrderItem getOrderItem() { return orderItem; }
    public ShopOrder getOrder() { return order; }
    public Customer getCustomer() { return customer; }
    public BigInteger getQuantity() { return quantity; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public AfterSaleStatus getStatus() { return status; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public AfterSaleResult getResult() { return result; }
    public LocalDateTime getProcessedAt() { return processedAt; }
}
