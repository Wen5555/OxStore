package com.team.shop.agent;

/** ACP-compatible error body. Keep this separate from the existing Web ApiResponse envelope. */
public record AgentErrorResponse(String type, String code, String message, String param) {
    public static AgentErrorResponse invalid(String code, String message, String param) {
        return new AgentErrorResponse("invalid_request", code, message, param);
    }
}
