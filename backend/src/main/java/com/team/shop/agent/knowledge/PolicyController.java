package com.team.shop.agent.knowledge;

import com.team.shop.dto.ApiResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Seller-JWT endpoints for the five-category merchant knowledge base (AG-037). */
@RestController
@RequestMapping("/api/admin/agent/knowledge")
public class PolicyController {
    private final PolicyService service;

    public PolicyController(PolicyService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<PolicyService.PolicyResponse>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean published) {
        return ApiResponse.ok(service.list(category, published));
    }

    @PostMapping
    public ApiResponse<PolicyService.PolicyResponse> create(@RequestBody PolicyService.CreatePolicyRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<PolicyService.PolicyResponse> update(@PathVariable Long id,
                                                            @RequestBody PolicyService.UpdatePolicyRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok(Map.of("id", id));
    }
}
