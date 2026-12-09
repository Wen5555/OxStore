package com.team.shop.dto.response;

import com.team.shop.entity.OrderItem;

public record OrderItemResponse(
        String orderItemId,
        String productId,
        String productName,
        String unitPrice,
        String quantity,
        String lineAmount,
        String afterSaleId) {
    public static OrderItemResponse from(OrderItem item) {
        return from(item, null);
    }

    public static OrderItemResponse from(OrderItem item, String afterSaleId) {
        return new OrderItemResponse(
                item.getId().toString(),
                item.getProduct().getId().toString(),
                item.getProductNameSnapshot(),
                item.getUnitPriceSnapshot().toPlainString(),
                item.getQuantitySnapshot().toString(),
                item.getLineAmountSnapshot().toPlainString(),
                afterSaleId);
    }
}
