package com.team.shop.entity;

import com.team.shop.domain.LogisticsStatus;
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
 * 订单物流（一单一行，order_id 唯一，随整单生命周期读取，不做多包裹）。发货时写入承运商与运单号，
 * 初始 status 为 null（“暂无物流跟踪信息”）；之后由内部 LogisticsSimulator 只向前推进。
 * 运单号可被商家覆盖更正，不保留业务历史号。exceptionMessage 只是展示用的固定异常提示，
 * 不是订单或物流主状态。独立成表，因此订单终态保护不会阻止物流更新。
 */
@Entity
@Table(name = "order_logistics", uniqueConstraints = {
        @UniqueConstraint(name = "uk_order_logistics_order", columnNames = "order_id")})
public class OrderLogistics {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private ShopOrder order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "carrier_code", nullable = false)
    private LogisticsCarrier carrier;

    @Column(name = "tracking_no", nullable = false)
    private String trackingNo;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private LogisticsStatus status;

    @Column(name = "status_time")
    private LocalDateTime statusTime;

    @Column(name = "exception_message")
    private String exceptionMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected OrderLogistics() {
    }

    public OrderLogistics(ShopOrder order, LogisticsCarrier carrier, String trackingNo, LocalDateTime now) {
        this.order = order;
        this.carrier = carrier;
        this.trackingNo = trackingNo;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** 覆盖更正运单号（承运商保持不变）。 */
    public void correctTrackingNo(String trackingNo, LocalDateTime now) {
        this.trackingNo = trackingNo;
        this.updatedAt = now;
    }

    /** 记录推进到的物流状态与状态时间；是否合法（只进不退）由数据库触发器兜底。 */
    public void advanceTo(LogisticsStatus next, LocalDateTime statusTime, LocalDateTime now) {
        this.status = next;
        this.statusTime = statusTime;
        this.updatedAt = now;
    }

    public void markException(String message, LocalDateTime now) {
        this.exceptionMessage = message;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public ShopOrder getOrder() { return order; }
    public LogisticsCarrier getCarrier() { return carrier; }
    public String getTrackingNo() { return trackingNo; }
    public LogisticsStatus getStatus() { return status; }
    public LocalDateTime getStatusTime() { return statusTime; }
    public String getExceptionMessage() { return exceptionMessage; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
