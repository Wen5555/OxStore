package com.team.shop.agent.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.agent.AgentProtocol;
import com.team.shop.domain.ChatAuditSource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ACP stage-4 Chat endpoint. Gateway auth, version and idempotency are applied by the Agent filter chain. */
@RestController
@RequestMapping("/api/agent/chat")
public class AgentChatController {
    private final AgentChatService service;

    public AgentChatController(AgentChatService service) {
        this.service = service;
    }

    @PostMapping
    public AgentChatResponse chat(@RequestBody(required = false) JsonNode body, HttpServletRequest request) {
        AgentChatRequest parsed = AgentChatRequest.parse(body);
        Object merchant = request.getAttribute(AgentProtocol.MERCHANT_ATTRIBUTE);
        String trace = AgentChatService.normalizeTrace(request.getHeader("X-Request-Id"));
        return service.handle(parsed, ChatAuditSource.PLATFORM,
                merchant == null ? null : String.valueOf(merchant), trace, null).response();
    }
}
