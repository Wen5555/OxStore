package com.team.shop.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.AgentCartStatus;
import com.team.shop.domain.BusinessTime;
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
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * Agent+ ACP 购物车头部（V13，AG-014）。一辆车属于一个商户：所有查询都必须同时给出商户标识和对外编号，
 * 商户之间互不可见。商品行在 {@link AgentCartItem}，PUT 是全量替换（先删旧行再写新行，同一事务）。
 *
 * <p>购物车只做估价：不扣库存、不预占、不触发支付。{@code IN_PROGRESS} 可替换；{@code CANCELED} 是终态，
 * 车和行都保留为最终快照（取消响应返回的就是它），数据库触发器拒绝再修改，也拒绝删除。
 * “过期”不是状态，由 {@code expiresAt} 推出（空表示不过期）；创建后 24 小时过期，成功替换续期 24 小时。
 */
@Entity
@Table(name = "agent_cart", uniqueConstraints = @UniqueConstraint(name = "uk_agent_cart_public", columnNames = "public_id"))
public class AgentCart {
    /** Cart lifetime: set when it is created and again by every successful full replacement. */
    public static final Duration LIFETIME = Duration.ofHours(24);

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern PUBLIC_ID = Pattern.compile("^[A-Za-z0-9_-]{3,40}$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The id the platform sees (for example {@code cart_8f3a...}). */
    @Column(name = "public_id", nullable = false, updatable = false, length = 40)
    private String publicId;

    @Column(name = "merchant_id", nullable = false, updatable = false, length = 64)
    private String merchantId;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private AgentCartStatus status = AgentCartStatus.IN_PROGRESS;

    @Column(nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency = "CNY";

    @Column(name = "buyer_json", nullable = false, columnDefinition = "LONGTEXT")
    private String buyerJson = "{}";

    /** Null means "never expires" (the platform may clear it). */
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    /** Counts successful updates; JPA also uses it for optimistic locking. */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    protected AgentCart() {
    }

    public static AgentCart open(String publicId, String merchantId, String buyerJson, LocalDateTime now) {
        AgentCart c = new AgentCart();
        if (publicId == null || !PUBLIC_ID.matcher(publicId).matches()) {
            throw new BizException("购物车编号只能含字母、数字、下划线和连字符，长度 3～40。");
        }
        if (merchantId == null || merchantId.isBlank() || merchantId.length() > 64) {
            throw new BizException("商户标识不能为空且不超过 64 个字符。");
        }
        if (now == null) throw new BizException("创建时间不能为空。");
        c.publicId = publicId;
        c.merchantId = merchantId;
        c.buyerJson = requireBuyer(buyerJson);
        c.expiresAt = now.plus(LIFETIME);
        c.createdAt = now;
        c.updatedAt = now;
        return c;
    }

    /**
     * A successful full replacement: the buyer is replaced and the expiry renewed to {@code now + 24 h}.
     * The lines are replaced by the caller in the same transaction.
     */
    public void replace(String buyerJson, LocalDateTime now) {
        requireInProgress();
        this.buyerJson = requireBuyer(buyerJson);
        this.expiresAt = now.plus(LIFETIME);
    }

    /** The platform may clear the expiry; the cart then lives until it is cancelled. */
    public void clearExpiry() {
        requireInProgress();
        this.expiresAt = null;
    }

    /** IN_PROGRESS -> CANCELED. The cart and its lines stay as the final snapshot. */
    public void cancel(LocalDateTime now) {
        requireInProgress();
        this.status = AgentCartStatus.CANCELED;
        this.canceledAt = now;
    }

    /** Expired means {@code expires_at <= now}; a cart without an expiry never expires. */
    public boolean isExpired(LocalDateTime now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }

    /** What the platform may still read or change: in progress and not expired. */
    public boolean isLive(LocalDateTime now) {
        return status == AgentCartStatus.IN_PROGRESS && !isExpired(now);
    }

    private void requireInProgress() {
        if (status.isTerminal()) throw new StateConflictException("购物车已取消，不能再修改。");
    }

    private static String requireBuyer(String buyerJson) {
        String buyer = buyerJson == null ? "{}" : buyerJson;
        try {
            JsonNode node = MAPPER.readTree(buyer);
            if (node == null || !node.isObject()) throw new BizException("买家信息必须是 JSON 对象。");
        } catch (JsonProcessingException ex) {
            throw new BizException("买家信息不是合法 JSON。");
        }
        return buyer;
    }

    @PrePersist
    @PreUpdate
    void touchUpdatedAt() {
        updatedAt = BusinessTime.now();
    }

    public Long getId() { return id; }
    public String getPublicId() { return publicId; }
    public String getMerchantId() { return merchantId; }
    public AgentCartStatus getStatus() { return status; }
    public String getCurrency() { return currency; }
    public String getBuyerJson() { return buyerJson; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public long getVersion() { return version; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public LocalDateTime getCanceledAt() { return canceledAt; }
}
