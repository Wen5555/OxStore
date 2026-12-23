package com.team.shop.agent.audit;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.ChatAuditSource;
import com.team.shop.entity.AgentChatAuditLog;

/** Sanitized audit view. The table has no question/answer/prompt/key columns to begin with. */
public record AgentAuditResponse(
        Long id,
        ChatAuditSource source,
        String merchantId,
        String sessionId,
        String traceId,
        String provider,
        String model,
        boolean modelCalled,
        int latencyMs,
        Integer promptTokens,
        Integer completionTokens,
        String upstreamRequestId,
        boolean fallbackUsed,
        String fallbackReason,
        boolean guardBlocked,
        String guardReason,
        String faultInjected,
        String createdAt
) {
    public static AgentAuditResponse from(AgentChatAuditLog audit) {
        return new AgentAuditResponse(
                audit.getId(),
                audit.getSource(),
                audit.getMerchantId(),
                audit.getSessionId(),
                audit.getTraceId(),
                audit.getProvider(),
                audit.getModel(),
                audit.isModelCalled(),
                audit.getLatencyMs(),
                audit.getPromptTokens(),
                audit.getCompletionTokens(),
                audit.getUpstreamRequestId(),
                audit.isFallbackUsed(),
                audit.getFallbackReason(),
                audit.isGuardBlocked(),
                audit.getGuardReason(),
                audit.getFaultInjected(),
                audit.getCreatedAt() == null ? null : BusinessTime.toIsoUtc(audit.getCreatedAt()));
    }
}
