package com.team.shop.agent.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.agent.chat.AgentChatService;
import com.team.shop.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Seller-JWT sandbox endpoint; unlike platform Chat it has no idempotency receipt and always writes source=SANDBOX. */
@RestController
@RequestMapping("/api/admin/agent/sandbox")
public class AgentSandboxController {
    private final AgentSandboxService sandbox;

    public AgentSandboxController(AgentSandboxService sandbox) {
        this.sandbox = sandbox;
    }

    @PostMapping("/chat")
    public ApiResponse<AgentSandboxService.SandboxChatResponse> chat(
            @RequestBody(required = false) JsonNode body, HttpServletRequest request) {
        String trace = AgentChatService.normalizeTrace(request.getHeader("X-Request-Id"));
        return ApiResponse.ok(sandbox.run(body, trace));
    }
}
