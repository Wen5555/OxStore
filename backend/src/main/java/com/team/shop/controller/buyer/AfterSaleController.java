package com.team.shop.controller.buyer;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.response.AfterSaleResponse;
import com.team.shop.service.AfterSaleQueryService;
import com.team.shop.service.AfterSaleService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
public class AfterSaleController {
    private final AfterSaleService afterSales;
    private final AfterSaleQueryService queries;

    public AfterSaleController(AfterSaleService afterSales, AfterSaleQueryService queries) {
        this.afterSales = afterSales;
        this.queries = queries;
    }

    @GetMapping("/api/me/after-sales/{afterSaleId}")
    public ApiResponse<AfterSaleResponse> getMine(@PathVariable Long afterSaleId) {
        return ApiResponse.ok(queries.getMine(afterSaleId));
    }

    @PostMapping("/api/me/orders/{orderId}/items/{orderItemId}/after-sales")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AfterSaleResponse> create(
            @PathVariable String orderId,
            @PathVariable String orderItemId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ApiResponse.ok(afterSales.create(orderId, orderItemId, body, idempotencyKey));
    }
}
