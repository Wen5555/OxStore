package com.team.shop.agent;

import java.util.Set;

/** Shared protocol constants and request helpers for Agent+ endpoints. */
public final class AgentProtocol {
    public static final String API_VERSION = "2026-11-19";
    public static final String MERCHANT_ATTRIBUTE = AgentProtocol.class.getName() + ".merchantId";
    public static final String AGENT_REQUEST_ATTRIBUTE = AgentProtocol.class.getName() + ".agentRequest";
    public static final String IDEMPOTENCY_KEY_ATTRIBUTE = AgentProtocol.class.getName() + ".idempotencyKey";
    public static final String CHECKOUT_SESSION_ATTRIBUTE = AgentProtocol.class.getName() + ".checkoutSession";
    public static final Set<String> AGENT_ROOTS = Set.of("/carts", "/checkout_sessions", "/api/agent/", "/.well-known/acp.json");

    private AgentProtocol() { }

    public static boolean isAgentPath(String path) {
        if (path == null) return false;
        return path.equals("/carts") || path.startsWith("/carts/")
                || path.equals("/checkout_sessions") || path.startsWith("/checkout_sessions/")
                || path.startsWith("/api/agent/") || path.equals("/.well-known/acp.json");
    }

    public static boolean isUuidV4(String value) {
        return value != null && value.matches(
                "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");
    }
}
