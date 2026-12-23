package com.team.shop.agent.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.agent.chat.AgentChatOutcome;
import com.team.shop.agent.chat.AgentChatRequest;
import com.team.shop.agent.chat.AgentChatService;
import com.team.shop.agent.config.AgentProperties;
import com.team.shop.domain.ChatAuditSource;
import com.team.shop.exception.BizException;
import com.team.shop.exception.ForbiddenException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Seller sandbox: same read-only Chat path, marked SANDBOX and optionally fault-injected only when enabled. */
@Service
public class AgentSandboxService {
    private final AgentChatService chat;
    private final AgentProperties properties;
    private final ObjectMapper mapper;

    public AgentSandboxService(AgentChatService chat, AgentProperties properties, ObjectMapper mapper) {
        this.chat = chat;
        this.properties = properties;
        this.mapper = mapper;
    }

    public SandboxChatResponse run(JsonNode rawBody, String traceId) {
        if (rawBody == null || !rawBody.isObject()) throw new BizException("请求体须为 JSON 对象");
        ObjectNode body = ((ObjectNode) rawBody).deepCopy();
        String fault = readFault(body);

        JsonNode session = body.get("session_id");
        if (session == null || session.isNull()
                || (session.isTextual() && session.asText().isBlank())) {
            body.put("session_id", "sandbox-" + UUID.randomUUID());
        }
        if (body.has("product_id") && !body.has("context")) {
            body.putObject("context").set("product_id", body.get("product_id"));
        }
        AgentChatRequest request;
        try {
            request = AgentChatRequest.parse(body);
        } catch (AgentProtocolException protocol) {
            throw new BizException(protocol.getMessage());
        }
        AgentChatOutcome outcome = chat.handle(request, ChatAuditSource.SANDBOX, null, traceId, fault);
        return new SandboxChatResponse(outcome.response().answer(), outcome.response().products(),
                AgentAuditResponse.from(outcome.audit()));
    }

    private String readFault(ObjectNode body) {
        JsonNode node = body.remove("fault");
        if (node == null || node.isNull()) return null;
        if (!node.isTextual()) throw new BizException("fault 须为字符串");
        String value = node.asText().strip().toUpperCase(Locale.ROOT);
        if (value.isEmpty() || value.equals("NONE")) return null;
        if (!AgentChatService.SANDBOX_FAULTS.contains(value)) throw new BizException("未知的沙箱故障类型");
        if (!properties.getSandbox().isFaultInjectionEnabled()) {
            throw new ForbiddenException("沙箱故障注入仅测试环境开放");
        }
        return value;
    }

    public record SandboxChatResponse(String answer, List<String> products, AgentAuditResponse audit) {
    }
}
