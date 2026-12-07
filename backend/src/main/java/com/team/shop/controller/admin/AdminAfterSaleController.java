package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.AfterSaleResponse;
import com.team.shop.dto.response.PageResponse;
import com.team.shop.security.UserIdentity;
import com.team.shop.service.AfterSaleQueryService;
import com.team.shop.service.AfterSaleResultService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminAfterSaleController {
    private final AfterSaleQueryService queries;
    private final AfterSaleResultService results;

    public AdminAfterSaleController(AfterSaleQueryService queries, AfterSaleResultService results) {
        this.queries = queries;
        this.results = results;
    }

    @GetMapping("/api/admin/after-sales")
    public ApiResponse<PageResponse<AfterSaleResponse>> listAll(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal UserIdentity identity) {
        return ApiResponse.ok(queries.listAll(page, size, identity));
    }

    @GetMapping("/api/admin/after-sales/{afterSaleId}")
    public ApiResponse<AfterSaleResponse> getAny(
            @PathVariable Long afterSaleId,
            @AuthenticationPrincipal UserIdentity identity) {
        return ApiResponse.ok(queries.getAny(afterSaleId, identity));
    }

    @org.springframework.web.bind.annotation.PostMapping("/api/admin/after-sales/{afterSaleId}/result")
    public ApiResponse<AfterSaleResponse> registerResult(
            @PathVariable Long afterSaleId,
            @org.springframework.web.bind.annotation.RequestBody JsonNode body,
            @AuthenticationPrincipal UserIdentity identity) {
        return ApiResponse.ok(results.register(afterSaleId, body, identity));
    }
}
