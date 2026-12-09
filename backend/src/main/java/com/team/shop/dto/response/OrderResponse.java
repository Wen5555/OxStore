package com.team.shop.dto.response;

import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.ShopOrder;

import java.util.ArrayList;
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
        List<String> allowedActions,
        String contractVersion,
        com.team.shop.entity.OrderDeliveryAddress deliveryAddress,
        String paidAt,
        PaymentInfoResponse payment,
        List<RefundResponse> refunds,
        boolean hasAfterSale,
        LogisticsResponse logistics) {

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
                order.isChallengeC()
                        ? allowedActions(order.getStatus(), sellerView, false, false)
                        : List.of(),
                order.getContractVersion().name(), order.getDeliveryAddress(),
                order.getPaidAt() == null ? null : order.getPaidAt().toString(),
                new PaymentInfoResponse(
                        order.isChallengeC()
                                ? order.getPaidAt() == null ? "UNPAID" : "PAID"
                                : "UNKNOWN",
                        null,
                        order.getPaidAt() == null ? null : order.getPaidAt().toString(),
                        null),
                List.of(),
                false,
                null);
    }

    public static List<String> allowedActions(
            OrderStatus status,
            boolean sellerView,
            boolean hasAfterSale,
            boolean hasEligibleAfterSaleItem) {
        if (status == OrderStatus.COMPLETED) {
            if (sellerView) {
                return List.of("VIEW_LOGISTICS", "CORRECT_TRACKING");
            }
            return hasEligibleAfterSaleItem
                    ? List.of("VIEW_LOGISTICS", "APPLY_AFTER_SALE")
                    : List.of("VIEW_LOGISTICS");
        }
        if (status == OrderStatus.CANCELLED) {
            return List.of();
        }
        if (!sellerView) {
            if (status == OrderStatus.PENDING_PAYMENT) {
                return List.of("PAY", "CANCEL");
            }
            if (status == OrderStatus.SHIPPED) {
                List<String> actions = new ArrayList<>(List.of("CONFIRM_RECEIPT", "VIEW_LOGISTICS"));
                if (hasEligibleAfterSaleItem) {
                    actions.add("APPLY_AFTER_SALE");
                }
                return List.copyOf(actions);
            }
            return List.of("CANCEL");
        }
        return switch (status) {
            case PENDING_PAYMENT -> List.of("CANCEL");
            case PAID -> List.of("CONFIRM", "CANCEL");
            case PLACED -> List.of("CONFIRM", "CANCEL");
            case CONFIRMED -> List.of("PREPARE", "CANCEL");
            case PREPARED -> List.of("SHIP", "CANCEL");
            case SHIPPED -> hasAfterSale
                    ? List.of("VIEW_LOGISTICS", "CORRECT_TRACKING")
                    : List.of("VIEW_LOGISTICS", "CORRECT_TRACKING", "CANCEL");
            case COMPLETED, CANCELLED -> List.of();
        };
    }
}
