package com.team.shop.agent;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Validates merchant identity, protocol version and POST idempotency headers before Agent controllers. */
@Component
public class AgentSecurityFilter extends OncePerRequestFilter {
    private final String merchantApiKey;
    /** Public, non-secret identity of the merchant; this is what idempotency receipts store (never the key). */
    private final String merchantId;

    public AgentSecurityFilter(@Value("${agent.merchant-api-key:${AGENT_MERCHANT_API_KEY:}}") String merchantApiKey,
                               @Value("${agent.merchant-id:acp-platform}") String merchantId) {
        this.merchantApiKey = merchantApiKey == null ? "" : merchantApiKey.trim();
        this.merchantId = merchantId == null ? "" : merchantId.trim();
        if (this.merchantId.isEmpty() || this.merchantId.length() > 64) {
            throw new IllegalStateException("agent.merchant-id must be 1..64 characters");
        }
        if (!this.merchantApiKey.isEmpty() && this.merchantId.equals(this.merchantApiKey)) {
            throw new IllegalStateException("agent.merchant-id must not be the merchant API key");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !AgentProtocol.isAgentPath(request.getRequestURI().substring(request.getContextPath().length()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (merchantApiKey.isEmpty() || authorization == null || !authorization.startsWith("Bearer ")
                || !constantTimeEquals(merchantApiKey, authorization.substring("Bearer ".length()).trim())) {
            AgentErrorWriter.write(response, 401,
                    AgentErrorResponse.invalid("UNAUTHORIZED", "商户认证失败", "$.headers.Authorization"));
            return;
        }
        if (!AgentProtocol.API_VERSION.equals(request.getHeader("API-Version"))) {
            AgentErrorWriter.write(response, 400,
                    AgentErrorResponse.invalid("INVALID_PARAMS", "API-Version 必须为 2026-11-19", "$.headers.API-Version"));
            return;
        }
        request.setAttribute(AgentProtocol.MERCHANT_ATTRIBUTE, merchantId);
        request.setAttribute(AgentProtocol.AGENT_REQUEST_ATTRIBUTE, Boolean.TRUE);
        if ("POST".equalsIgnoreCase(request.getMethod())) {
            String key = request.getHeader("Idempotency-Key");
            if (!AgentProtocol.isUuidV4(key) || key.length() > 255) {
                AgentErrorWriter.write(response, 400,
                        AgentErrorResponse.invalid("INVALID_PARAMS", "Idempotency-Key 必须是 UUID v4 且不超过 255 个字符",
                                "$.headers.Idempotency-Key"));
                return;
            }
            request.setAttribute(AgentProtocol.IDEMPOTENCY_KEY_ATTRIBUTE, key);
        }
        chain.doFilter(request, response);
    }

    private boolean constantTimeEquals(String left, String right) {
        if (left.length() != right.length()) return false;
        int result = 0;
        for (int i = 0; i < left.length(); i++) result |= left.charAt(i) ^ right.charAt(i);
        return result == 0;
    }
}
