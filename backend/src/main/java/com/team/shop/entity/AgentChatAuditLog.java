package com.team.shop.entity;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.ChatAuditSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 导购问答的脱敏审计（V15，AG-017）。只记标志、耗时和用量：<b>不记问题、回答、提示词、密钥和顾客信息</b>，
 * 表里也没有这些列。被守卫拦截的请求不算模型调用。写入后不再修改。用三个工厂方法之一构造。
 */
@Entity
@Table(name = "agent_chat_audit_log")
public class AgentChatAuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 10)
    private ChatAuditSource source;

    @Column(name = "merchant_id", updatable = false, length = 64)
    private String merchantId;

    @Column(name = "session_id", nullable = false, updatable = false, length = 2000)
    private String sessionId;

    @Column(name = "trace_id", updatable = false, length = 64)
    private String traceId;

    @Column(updatable = false, length = 40)
    private String provider;

    @Column(updatable = false, length = 80)
    private String model;

    @Column(name = "model_called", nullable = false, updatable = false)
    private boolean modelCalled;

    @Column(name = "latency_ms", nullable = false, updatable = false)
    private int latencyMs;

    @Column(name = "prompt_tokens", updatable = false)
    private Integer promptTokens;

    @Column(name = "completion_tokens", updatable = false)
    private Integer completionTokens;

    @Column(name = "upstream_request_id", updatable = false, length = 128)
    private String upstreamRequestId;

    @Column(name = "fallback_used", nullable = false, updatable = false)
    private boolean fallbackUsed;

    @Column(name = "fallback_reason", updatable = false, length = 40)
    private String fallbackReason;

    @Column(name = "guard_blocked", nullable = false, updatable = false)
    private boolean guardBlocked;

    @Column(name = "guard_reason", updatable = false, length = 40)
    private String guardReason;

    @Column(name = "fault_injected", updatable = false, length = 40)
    private String faultInjected;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected AgentChatAuditLog() {
    }

    private AgentChatAuditLog(ChatAuditSource source, String merchantId, String sessionId, long latencyMs) {
        if (source == null) throw new IllegalArgumentException("source is required");
        if (sessionId == null || sessionId.isBlank()) throw new IllegalArgumentException("sessionId is required");
        this.source = source;
        this.merchantId = cut(merchantId, 64);
        this.sessionId = cut(sessionId, 2000);
        this.latencyMs = (int) Math.min(Math.max(latencyMs, 0), Integer.MAX_VALUE);
        this.createdAt = BusinessTime.now();
    }

    /** 守卫直接拒答：没有调用模型。 */
    public static AgentChatAuditLog blocked(ChatAuditSource source, String merchantId, String sessionId,
                                            long latencyMs, String guardReason) {
        AgentChatAuditLog log = new AgentChatAuditLog(source, merchantId, sessionId, latencyMs);
        log.guardBlocked = true;
        log.guardReason = cut(guardReason, 40);
        return log;
    }

    /** 真实调用了模型。{@code fallbackReason} 非空表示最终用了确定性降级答复（超时、限流、核验失败等）。 */
    public static AgentChatAuditLog modelCall(ChatAuditSource source, String merchantId, String sessionId,
                                              long latencyMs, String provider, String model, Integer promptTokens,
                                              Integer completionTokens, String upstreamRequestId,
                                              String fallbackReason) {
        if (provider == null || provider.isBlank()) throw new IllegalArgumentException("provider is required");
        AgentChatAuditLog log = new AgentChatAuditLog(source, merchantId, sessionId, latencyMs);
        log.modelCalled = true;
        log.provider = cut(provider, 40);
        log.model = cut(model, 80);
        log.promptTokens = promptTokens;
        log.completionTokens = completionTokens;
        log.upstreamRequestId = cut(upstreamRequestId, 128);
        log.fallbackUsed = fallbackReason != null;
        log.fallbackReason = cut(fallbackReason, 40);
        return log;
    }

    /** 没有调用模型、直接用降级答复（例如没有配置模型密钥，或沙箱模拟上游故障）。 */
    public static AgentChatAuditLog fallbackOnly(ChatAuditSource source, String merchantId, String sessionId,
                                                 long latencyMs, String fallbackReason) {
        AgentChatAuditLog log = new AgentChatAuditLog(source, merchantId, sessionId, latencyMs);
        log.fallbackUsed = true;
        log.fallbackReason = cut(fallbackReason, 40);
        return log;
    }

    public AgentChatAuditLog traceId(String value) {
        this.traceId = cut(value, 64);
        return this;
    }

    /** 只有沙箱记录能带注入的故障。 */
    public AgentChatAuditLog faultInjected(String value) {
        if (value != null && source != ChatAuditSource.SANDBOX) {
            throw new IllegalStateException("fault injection is sandbox-only");
        }
        this.faultInjected = cut(value, 40);
        return this;
    }

    private static String cut(String value, int max) {
        if (value == null || value.codePointCount(0, value.length()) <= max) return value;
        return value.substring(0, value.offsetByCodePoints(0, max));
    }

    public Long getId() { return id; }
    public ChatAuditSource getSource() { return source; }
    public String getMerchantId() { return merchantId; }
    public String getSessionId() { return sessionId; }
    public String getTraceId() { return traceId; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public boolean isModelCalled() { return modelCalled; }
    public int getLatencyMs() { return latencyMs; }
    public Integer getPromptTokens() { return promptTokens; }
    public Integer getCompletionTokens() { return completionTokens; }
    public String getUpstreamRequestId() { return upstreamRequestId; }
    public boolean isFallbackUsed() { return fallbackUsed; }
    public String getFallbackReason() { return fallbackReason; }
    public boolean isGuardBlocked() { return guardBlocked; }
    public String getGuardReason() { return guardReason; }
    public String getFaultInjected() { return faultInjected; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
