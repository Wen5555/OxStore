package com.team.shop.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.exception.BizException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * Agent+ 幂等回执（V11，AG-015）：同一（商户、方法、实际资源路径、幂等键）只保存第一次成功（2xx）的响应。
 * 4xx/5xx 不保存。{@code requestDigest} 是规范化请求体摘要，用来区分“同键同体重放”和“同键异体”。
 * 写入后内容不可改（数据库触发器同样拒绝），只有 {@code expiresAt} 按保留规则变化。
 *
 * <p>保留规则由数据库维护：无关联会话的回执在写入后 24 小时到期；关联会话的回执在会话进行中没有到期时间，
 * 会话结束后再保留 24 小时。到期前不得删除。{@link #retentionEnd} 用 Java 重现同一规则，只用于没有触发器的
 * 测试库（H2）和写入后立即读取的场景。
 */
@Entity
@Table(name = "agent_idempotency_record", uniqueConstraints = @UniqueConstraint(
        name = "uk_agent_idem_scope",
        columnNames = {"merchant_id", "http_method", "resource_path", "idempotency_key"}))
public class IdempotencyRecord {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern METHOD = Pattern.compile("^[A-Z]{3,7}$");
    private static final Pattern KEY = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern DIGEST = Pattern.compile("^[0-9a-fA-F]{64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false, length = 64)
    private String merchantId;

    @Column(name = "http_method", nullable = false, updatable = false, length = 7)
    private String httpMethod;

    /** The actual resource path (with the real id), without query string. */
    @Column(name = "resource_path", nullable = false, updatable = false, length = 255)
    private String resourcePath;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String idempotencyKey;

    @Column(name = "request_digest", nullable = false, updatable = false, length = 64, columnDefinition = "CHAR(64)")
    private String requestDigest;

    @Column(name = "response_status", nullable = false, updatable = false)
    private int responseStatus;

    @Column(name = "response_body", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String responseBody;

    @Column(name = "checkout_session_id", updatable = false)
    private Long checkoutSessionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    protected IdempotencyRecord() {
    }

    /**
     * @param session the checkout session this request belongs to, or null for requests without one; the session
     *                decides the retention (see the class comment)
     */
    public static IdempotencyRecord store(String merchantId, String httpMethod, String resourcePath, String idempotencyKey,
                                          String requestDigest, int responseStatus, String responseBody,
                                          CheckoutSession session) {
        if (merchantId == null || merchantId.isBlank() || merchantId.length() > 64) {
            throw new BizException("商户标识不能为空且不超过 64 个字符。");
        }
        if (httpMethod == null || !METHOD.matcher(httpMethod).matches()) throw new BizException("HTTP 方法必须是大写字母。");
        if (resourcePath == null || !resourcePath.startsWith("/") || resourcePath.contains("?") || resourcePath.length() > 255) {
            throw new BizException("资源路径必须以 / 开头、不含查询串且不超过 255 个字符。");
        }
        if (idempotencyKey == null || !KEY.matcher(idempotencyKey).matches()) throw new BizException("幂等键必须是 UUID。");
        if (requestDigest == null || !DIGEST.matcher(requestDigest).matches()) throw new BizException("请求摘要必须是 64 位十六进制。");
        if (responseStatus < 200 || responseStatus > 299) throw new BizException("只保存成功（2xx）响应，失败响应不缓存。");
        try {
            if (responseBody == null || MAPPER.readTree(responseBody).isMissingNode()) throw new BizException("响应内容必须是合法 JSON。");
        } catch (JsonProcessingException ex) {
            throw new BizException("响应内容必须是合法 JSON。");
        }
        IdempotencyRecord r = new IdempotencyRecord();
        r.merchantId = merchantId;
        r.httpMethod = httpMethod;
        r.resourcePath = resourcePath;
        r.idempotencyKey = idempotencyKey;
        r.requestDigest = requestDigest;
        r.responseStatus = responseStatus;
        r.responseBody = responseBody;
        r.checkoutSessionId = session == null ? null : session.getId();
        r.createdAt = BusinessTime.now();
        r.expiresAt = retentionEnd(r.createdAt, session);
        return r;
    }

    /** The retention rule: 24 h after the write, or 24 h after the session ended (none while it is in progress). */
    public static LocalDateTime retentionEnd(LocalDateTime createdAt, CheckoutSession session) {
        if (session == null) return createdAt.plusHours(24);
        LocalDateTime terminal = session.terminalAt();
        return terminal == null ? null : terminal.plusHours(24);
    }

    /** Same digest means a replay; a different digest on the same scope is a conflicting reuse of the key. */
    public boolean isReplayOf(String digest) {
        return requestDigest.equalsIgnoreCase(digest);
    }

    public Long getId() { return id; }
    public String getMerchantId() { return merchantId; }
    public String getHttpMethod() { return httpMethod; }
    public String getResourcePath() { return resourcePath; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestDigest() { return requestDigest; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
    public Long getCheckoutSessionId() { return checkoutSessionId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
}
