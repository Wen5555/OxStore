package com.team.shop.service;

import com.team.shop.domain.OrderStatus;
import com.team.shop.dto.response.LogisticsResponse;
import com.team.shop.dto.response.OrderItemResponse;
import com.team.shop.dto.response.OrderResponse;
import com.team.shop.dto.response.PaymentAttemptResponse;
import com.team.shop.dto.response.PaymentInfoResponse;
import com.team.shop.dto.response.RefundResponse;
import com.team.shop.entity.AfterSaleApplication;
import com.team.shop.entity.OrderLogistics;
import com.team.shop.entity.PaymentAttempt;
import com.team.shop.entity.PaymentSuccess;
import com.team.shop.entity.RefundRecord;
import com.team.shop.entity.ShopOrder;
import com.team.shop.repository.AfterSaleApplicationRepository;
import com.team.shop.repository.OrderLogisticsRepository;
import com.team.shop.repository.PaymentAttemptRepository;
import com.team.shop.repository.PaymentSuccessRepository;
import com.team.shop.repository.RefundRecordRepository;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OrderResponseMapper {
    private final AfterSaleApplicationRepository afterSales;
    private final PaymentSuccessRepository paymentSuccesses;
    private final PaymentAttemptRepository paymentAttempts;
    private final RefundRecordRepository refunds;
    private final OrderLogisticsRepository logistics;

    public OrderResponseMapper(
            AfterSaleApplicationRepository afterSales,
            PaymentSuccessRepository paymentSuccesses,
            PaymentAttemptRepository paymentAttempts,
            RefundRecordRepository refunds,
            OrderLogisticsRepository logistics) {
        this.afterSales = afterSales;
        this.paymentSuccesses = paymentSuccesses;
        this.paymentAttempts = paymentAttempts;
        this.refunds = refunds;
        this.logistics = logistics;
    }

    public OrderResponse mapOne(ShopOrder order, boolean sellerView, boolean includeLogistics) {
        return mapAll(List.of(order), sellerView, includeLogistics).get(0);
    }

    public List<OrderResponse> mapAll(
            Collection<ShopOrder> orders,
            boolean sellerView,
            boolean includeLogistics) {
        if (orders.isEmpty()) {
            return List.of();
        }

        List<Long> orderIds = orders.stream().map(ShopOrder::getId).toList();
        List<AfterSaleApplication> applications = afterSales.findByOrderIdIn(orderIds);
        Map<Long, AfterSaleApplication> applicationByItemId = applications.stream()
                .collect(Collectors.toMap(application -> application.getOrderItem().getId(), Function.identity()));
        Map<Long, List<AfterSaleApplication>> applicationsByOrderId = applications.stream()
                .collect(Collectors.groupingBy(application -> application.getOrder().getId()));
        Map<Long, PaymentSuccess> successesByOrderId = paymentSuccesses.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.toMap(success -> success.getOrder().getId(), Function.identity()));
        Map<Long, List<RefundRecord>> refundsByOrderId = refunds.findByOrderIdInOrderByIdAsc(orderIds).stream()
                .collect(Collectors.groupingBy(refund -> refund.getOrder().getId()));

        List<Long> activeAttemptIds = orders.stream()
                .map(ShopOrder::getActivePaymentAttemptId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        Map<Long, PaymentAttempt> attemptsById = paymentAttempts.findAllById(activeAttemptIds).stream()
                .collect(Collectors.toMap(PaymentAttempt::getId, Function.identity()));

        Map<Long, OrderLogistics> logisticsByOrderId = includeLogistics
                ? logistics.findByOrderIdInWithCarrier(orderIds).stream()
                        .collect(Collectors.toMap(row -> row.getOrder().getId(), Function.identity()))
                : Map.of();

        return orders.stream()
                .map(order -> toResponse(
                        order,
                        sellerView,
                        includeLogistics,
                        applicationByItemId,
                        applicationsByOrderId,
                        successesByOrderId,
                        attemptsById,
                        refundsByOrderId,
                        logisticsByOrderId))
                .toList();
    }

    private OrderResponse toResponse(
            ShopOrder order,
            boolean sellerView,
            boolean includeLogistics,
            Map<Long, AfterSaleApplication> applicationByItemId,
            Map<Long, List<AfterSaleApplication>> applicationsByOrderId,
            Map<Long, PaymentSuccess> successesByOrderId,
            Map<Long, PaymentAttempt> attemptsById,
            Map<Long, List<RefundRecord>> refundsByOrderId,
            Map<Long, OrderLogistics> logisticsByOrderId) {
        List<AfterSaleApplication> orderApplications =
                applicationsByOrderId.getOrDefault(order.getId(), List.of());
        boolean hasAfterSale = !orderApplications.isEmpty();
        boolean canApplyAfterSale = (order.getStatus() == OrderStatus.SHIPPED
                || order.getStatus() == OrderStatus.COMPLETED)
                && order.getItems().stream()
                        .anyMatch(item -> !applicationByItemId.containsKey(item.getId()));

        List<OrderItemResponse> items = order.getItems().stream()
                .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                .map(item -> {
                    AfterSaleApplication application = applicationByItemId.get(item.getId());
                    return OrderItemResponse.from(
                            item, application == null ? null : application.getId().toString());
                })
                .toList();

        PaymentSuccess success = successesByOrderId.get(order.getId());
        PaymentAttempt activeAttempt = order.getActivePaymentAttemptId() == null
                ? null
                : attemptsById.get(order.getActivePaymentAttemptId());
        String paymentStatus = !order.isChallengeC()
                ? "UNKNOWN"
                : success != null || order.getPaidAt() != null ? "PAID" : "UNPAID";
        PaymentInfoResponse payment = new PaymentInfoResponse(
                paymentStatus,
                success == null ? null : success.getMethod().name(),
                success != null
                        ? success.getPaidAt().toString()
                        : order.getPaidAt() == null ? null : order.getPaidAt().toString(),
                activeAttempt == null ? null : PaymentAttemptResponse.from(activeAttempt));

        List<RefundResponse> orderRefunds = refundsByOrderId.getOrDefault(order.getId(), List.of()).stream()
                .map(RefundResponse::from)
                .toList();
        OrderLogistics delivery = logisticsByOrderId.get(order.getId());
        LogisticsResponse logisticsResponse = includeLogistics
                && order.getStatus() != OrderStatus.CANCELLED
                && delivery != null
                ? LogisticsResponse.from(delivery)
                : null;

        return new OrderResponse(
                order.getId().toString(),
                order.getOrderNo(),
                order.getCustomer().getId().toString(),
                order.getStatus(),
                items,
                order.getTotalAmount().toPlainString(),
                order.getCreatedAt().toString(),
                order.getCancelledBy() == null ? null : order.getCancelledBy().name(),
                order.getCancelledAt() == null ? null : order.getCancelledAt().toString(),
                order.getCancelReason(),
                order.isChallengeC()
                        ? OrderResponse.allowedActions(
                                order.getStatus(), sellerView, hasAfterSale, canApplyAfterSale)
                        : List.of(),
                order.getContractVersion().name(),
                order.getDeliveryAddress(),
                order.getPaidAt() == null ? null : order.getPaidAt().toString(),
                payment,
                orderRefunds,
                hasAfterSale,
                logisticsResponse);
    }
}
