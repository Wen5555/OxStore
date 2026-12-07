package com.team.shop.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.LogisticsCarrierResponse;
import com.team.shop.dto.response.LogisticsResponse;
import com.team.shop.security.UserIdentity;
import com.team.shop.service.LogisticsService;
import com.team.shop.service.ShippingService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LogisticsController {
    private final LogisticsService logistics;
    private final ShippingService shipping;

    public LogisticsController(LogisticsService logistics, ShippingService shipping) {
        this.logistics = logistics;
        this.shipping = shipping;
    }

    @GetMapping("/api/logistics/carriers")
    public ApiResponse<List<LogisticsCarrierResponse>> carriers(
            @AuthenticationPrincipal UserIdentity identity) {
        return ApiResponse.ok(logistics.carriers(identity));
    }

    @GetMapping("/api/me/orders/{orderId}/logistics")
    public ApiResponse<LogisticsResponse> mine(@PathVariable Long orderId) {
        LogisticsResponse response = logistics.getMine(orderId);
        return response.status() == null
                ? ApiResponse.ok("暂无物流跟踪信息", response)
                : ApiResponse.ok(response);
    }

    @GetMapping("/api/admin/orders/{orderId}/logistics")
    public ApiResponse<LogisticsResponse> any(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserIdentity identity) {
        LogisticsResponse response = logistics.getAny(orderId, identity);
        return response.status() == null
                ? ApiResponse.ok("暂无物流跟踪信息", response)
                : ApiResponse.ok(response);
    }

    @PutMapping("/api/admin/orders/{orderId}/tracking-number")
    public ApiResponse<LogisticsResponse> correctTrackingNumber(
            @PathVariable Long orderId,
            @RequestBody JsonNode body,
            @AuthenticationPrincipal UserIdentity identity) {
        return ApiResponse.ok(shipping.correctTrackingNumber(orderId, body, identity));
    }
}
