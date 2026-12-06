package com.team.shop.dto.response;

import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.ShopOrder;

import java.util.Comparator;
import java.util.List;

public record OrderResponse(
        String orderId,
        String orderNo,
        String customerId,
        OrderStatus status,
        List<OrderItemResponse> items,
        String totalAmount,
        String createdAt,
        String cancelledBy,
        String cancelledAt,
        String cancelReason,
        List<String> allowedActions) {

    public static OrderResponse from(ShopOrder order, boolean sellerView) {
        return new OrderResponse(
                order.getId().toString(),
                order.getOrderNo(),
                order.getCustomer().getId().toString(),
                order.getStatus(),
                order.getItems().stream()
                        .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                        .map(OrderItemResponse::from)
                        .toList(),
                order.getTotalAmount().toPlainString(),
                order.getCreatedAt().toString(),
                order.getCancelledBy() == null ? null : order.getCancelledBy().name(),
                order.getCancelledAt() == null ? null : order.getCancelledAt().toString(),
                order.getCancelReason(),
                allowedActions(order.getStatus(), sellerView));
    }

    private static List<String> allowedActions(OrderStatus status, boolean sellerView) {
        if (status == OrderStatus.CANCELLED || status == OrderStatus.COMPLETED) {
            return List.of();
        }
        if (!sellerView) {
            return status == OrderStatus.SHIPPED ? List.of() : List.of("CANCEL");
        }
        // PENDING_PAYMENT/PAID 只出现在挑战 C 订单上（C-000 §2）；此处仅让枚举完整，客户侧 PAY 等新动作和
        // 售后/物流相关裁剪由 R1 按 C-000 §3.1 的 allowedActions 实现。
        return switch (status) {
            case PENDING_PAYMENT -> List.of("CANCEL");
            case PAID -> List.of("CONFIRM", "CANCEL");
            case PLACED -> List.of("CONFIRM", "CANCEL");
            case CONFIRMED -> List.of("PREPARE", "CANCEL");
            case PREPARED -> List.of("SHIP", "CANCEL");
            case SHIPPED -> List.of("COMPLETE", "CANCEL");
            case COMPLETED, CANCELLED -> List.of();
        };
    }
}
