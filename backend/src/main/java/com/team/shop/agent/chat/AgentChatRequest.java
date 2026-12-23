package com.team.shop.agent.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;

import java.util.ArrayList;
import java.util.List;

/** Validated, normalized input for both platform Chat and the seller sandbox. */
public record AgentChatRequest(String sessionId, String question, String productId, List<ChatMessage> history) {
    public static final int MAX_SESSION_ID = 2000;
    public static final int MAX_QUESTION = 2000;

    public static AgentChatRequest parse(JsonNode body) {
        if (body == null || body.isNull() || !body.isObject()) {
            throw invalid("请求体须为 JSON 对象", "$");
        }
        String sessionId = requiredText(body.get("session_id"), "$.session_id", "session_id", MAX_SESSION_ID);
        String question = requiredText(body.get("question"), "$.question", "question", MAX_QUESTION);

        String productId = null;
        List<ChatMessage> history = List.of();
        JsonNode context = body.get("context");
        if (context != null && !context.isNull()) {
            if (!context.isObject()) throw invalid("context 须为对象", "$.context");
            JsonNode product = context.get("product_id");
            if (product != null && !product.isNull()) {
                if (!product.isTextual() && !product.isIntegralNumber()) {
                    throw invalid("product_id 须为字符串", "$.context.product_id");
                }
                String candidate = product.asText().strip();
                if (!candidate.isEmpty()) productId = candidate;
            }
            JsonNode historyNode = context.get("history");
            if (historyNode != null && !historyNode.isNull()) {
                if (!historyNode.isArray()) throw invalid("history 须为数组", "$.context.history");
                List<ChatMessage> messages = new ArrayList<>();
                for (JsonNode item : historyNode) {
                    if (item == null || !item.isObject()) continue;
                    String rawRole = item.path("role").asText("user");
                    String role = "assistant".equalsIgnoreCase(rawRole.strip()) ? "assistant" : "user";
                    JsonNode contentNode = item.get("content");
                    String content = contentNode == null || contentNode.isNull() ? "" : contentNode.asText("");
                    messages.add(new ChatMessage(role, content));
                }
                history = List.copyOf(messages);
            }
        }
        return new AgentChatRequest(sessionId, question, productId, history);
    }

    private static String requiredText(JsonNode node, String param, String field, int maxCodePoints) {
        if (node == null || node.isNull()) throw invalid(field + " 必填", param);
        if (!node.isTextual()) throw invalid(field + " 须为字符串", param);
        String text = node.asText().strip();
        if (text.isEmpty()) throw invalid(field + " 不能为空", param);
        if (text.codePointCount(0, text.length()) > maxCodePoints) {
            throw invalid(field + " 不得超过 " + maxCodePoints + " 个字符", param);
        }
        return text;
    }

    private static AgentProtocolException invalid(String message, String param) {
        return new AgentProtocolException(400, AgentErrorResponse.invalid("INVALID_PARAMS", message, param));
    }
}
