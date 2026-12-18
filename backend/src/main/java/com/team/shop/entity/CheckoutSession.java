package com.team.shop.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.CheckoutSessionStatus;
import com.team.shop.exception.BizException;
import com.team.shop.exception.StateConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * Agent+ 结算会话（V11，AG-015）。保存平台发来的商品行（含各行单价快照，单位为分）与买家信息；创建和更新
 * 不扣库存。{@code IN_PROGRESS} 可全量替换，{@code COMPLETED} / {@code CANCELED} 为终态：数据库触发器同样拒绝
 * 再修改，也拒绝删除。完成时必须指向由本会话创建的订单（{@code shop_order.checkout_session_id} 唯一）。
 *
 * <p>{@code linesJson} 是原始行序的 JSON 数组，每行的具体字段由结算服务（AG-009）定义并校验；这里只保证它是
 * 非空数组，{@code buyerJson} 是对象。
 */
@Entity
@Table(name = "agent_checkout_session", uniqueConstraints = {
        @UniqueConstraint(name = "uk_agent_session_public", columnNames = "public_id"),
        @UniqueConstraint(name = "uk_agent_session_order", columnNames = "order_id")})
public class CheckoutSession {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern PUBLIC_ID = Pattern.compile("^[A-Za-z0-9_-]{3,40}$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The id the platform sees (for example {@code cs_8f3a...}). */
    @Column(name = "public_id", nullable = false, updatable = false, length = 40)
    private String publicId;

    @Column(name = "merchant_id", nullable = false, updatable = false, length = 64)
    private String merchantId;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private CheckoutSessionStatus status = CheckoutSessionStatus.IN_PROGRESS;

    @Column(nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency = "CNY";

    @Column(name = "buyer_json", nullable = false, columnDefinition = "LONGTEXT")
    private String buyerJson = "{}";

    @Column(name = "lines_json", nullable = false, columnDefinition = "LONGTEXT")
    private String linesJson;

    @Column(name = "total_cents", nullable = false)
    private long totalCents;

    /** The order created from this session; set together with COMPLETED. */
    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    protected CheckoutSession() {
    }

    public static CheckoutSession open(String publicId, String merchantId, String buyerJson, String linesJson, long totalCents) {
        CheckoutSession s = new CheckoutSession();
        if (publicId == null || !PUBLIC_ID.matcher(publicId).matches()) {
            throw new BizException("会话编号只能含字母、数字、下划线和连字符，长度 3～40。");
        }
        if (merchantId == null || merchantId.isBlank() || merchantId.length() > 64) {
            throw new BizException("商户标识不能为空且不超过 64 个字符。");
        }
        s.publicId = publicId;
        s.merchantId = merchantId;
        s.applyContent(buyerJson, linesJson, totalCents);
        s.createdAt = BusinessTime.now();
        s.updatedAt = s.createdAt;
        return s;
    }

    /** Full replacement of buyer and lines (the platform always sends the whole list). */
    public void replace(String buyerJson, String linesJson, long totalCents) {
        requireInProgress();
        applyContent(buyerJson, linesJson, totalCents);
    }

    /** IN_PROGRESS -> COMPLETED. {@code orderId} must be an order whose checkout_session_id is this session. */
    public void complete(Long orderId, LocalDateTime now) {
        requireInProgress();
        if (orderId == null) throw new BizException("完成会话必须指明由它创建的订单。");
        this.status = CheckoutSessionStatus.COMPLETED;
        this.orderId = orderId;
        this.completedAt = now;
    }

    /** IN_PROGRESS -> CANCELED. */
    public void cancel(LocalDateTime now) {
        requireInProgress();
        this.status = CheckoutSessionStatus.CANCELED;
        this.canceledAt = now;
    }

    private void requireInProgress() {
        if (status.isTerminal()) throw new StateConflictException("结算会话已结束，不能再修改。");
    }

    private void applyContent(String buyerJson, String linesJson, long totalCents) {
        // Validate all three before assigning any: a rejected call leaves the session as it was.
        String buyer = buyerJson == null ? "{}" : buyerJson;
        requireJson(buyer, true, "买家信息");
        requireJson(linesJson, false, "商品行");
        if (totalCents <= 0) throw new BizException("会话合计必须大于 0 分。");
        this.buyerJson = buyer;
        this.linesJson = linesJson;
        this.totalCents = totalCents;
    }

    private static void requireJson(String json, boolean object, String label) {
        try {
            JsonNode node = json == null ? null : MAPPER.readTree(json);
            boolean ok = node != null && (object ? node.isObject() : node.isArray() && node.size() > 0);
            if (!ok) throw new BizException(label + (object ? "必须是 JSON 对象。" : "必须是非空 JSON 数组。"));
        } catch (JsonProcessingException ex) {
            throw new BizException(label + "不是合法 JSON。");
        }
    }

    @PrePersist
    @PreUpdate
    void touchUpdatedAt() {
        updatedAt = BusinessTime.now();
    }

    public Long getId() { return id; }
    public String getPublicId() { return publicId; }
    public String getMerchantId() { return merchantId; }
    public CheckoutSessionStatus getStatus() { return status; }
    public String getCurrency() { return currency; }
    public String getBuyerJson() { return buyerJson; }
    public String getLinesJson() { return linesJson; }
    public long getTotalCents() { return totalCents; }
    public Long getOrderId() { return orderId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public LocalDateTime getCanceledAt() { return canceledAt; }

    /** When the session reached a terminal state, or null while it is in progress. */
    public LocalDateTime terminalAt() {
        return completedAt != null ? completedAt : canceledAt;
    }
}
