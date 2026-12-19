package com.team.shop.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * ACP-compatible error body. Keep this separate from the existing Web ApiResponse envelope.
 * {@code order} is present only on {@code ORDER_ALREADY_EXISTS}, where the course requires the original order object.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentErrorResponse(String type, String code, String message, String param, JsonNode order) {
    public static AgentErrorResponse invalid(String code, String message, String param) {
        return new AgentErrorResponse("invalid_request", code, message, param, null);
    }

    /** 409 body for a repeated {@code complete}: the type is request_not_idempotent and the first order is returned. */
    public static AgentErrorResponse orderAlreadyExists(JsonNode order) {
        return new AgentErrorResponse("request_not_idempotent", "ORDER_ALREADY_EXISTS",
                "该幂等键已成功创建订单，返回原订单。", "$.headers.Idempotency-Key", order);
    }
}
