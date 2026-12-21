package com.team.shop.controller.admin;

import com.team.shop.dto.ApiResponse;
import com.team.shop.service.AgentAdminStatusService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** /api/admin/** is protected by the existing SELLER JWT filter chain. */
@RestController
public class AdminAgentStatusController {
    private final AgentAdminStatusService status;

    public AdminAgentStatusController(AgentAdminStatusService status) { this.status = status; }

    @GetMapping({"/api/admin/agent/config", "/api/admin/agent/status"})
    public ApiResponse<AgentAdminStatusService.Status> get() { return ApiResponse.ok(status.inspect()); }
}
