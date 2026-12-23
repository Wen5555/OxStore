package com.team.shop.agent.audit;

import com.team.shop.domain.ChatAuditSource;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.PageResponse;
import com.team.shop.exception.BizException;
import com.team.shop.repository.AgentChatAuditLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Seller-only, read-only audit query. */
@RestController
@RequestMapping("/api/admin/agent")
public class AgentAuditController {
    private final AgentChatAuditLogRepository audits;

    public AgentAuditController(AgentChatAuditLogRepository audits) {
        this.audits = audits;
    }

    @GetMapping({"/audit-logs", "/audits"})
    public ApiResponse<PageResponse<AgentAuditResponse>> list(
            @RequestParam(required = false) ChatAuditSource source,
            @RequestParam(required = false) String sessionId,
            @RequestParam(required = false) Boolean fallbackUsed,
            @RequestParam(required = false) Boolean guardBlocked,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 1) throw new BizException("page 须为大于等于 1 的整数");
        if (size < 1 || size > 100) throw new BizException("size 须为 1 到 100 的整数");
        String session = sessionId == null || sessionId.isBlank() ? null : sessionId.strip();
        Page<com.team.shop.entity.AgentChatAuditLog> result = audits.search(
                source, session, fallbackUsed, guardBlocked, PageRequest.of(page - 1, size));
        return ApiResponse.ok(new PageResponse<>(result.getContent().stream().map(AgentAuditResponse::from).toList(),
                page, size, result.getTotalElements(), result.getTotalPages()));
    }
}
