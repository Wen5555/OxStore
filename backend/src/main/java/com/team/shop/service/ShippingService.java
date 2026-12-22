package com.team.shop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.LogisticsResponse;
import com.team.shop.entity.LogisticsCarrier;
import com.team.shop.entity.OrderLogistics;
import com.team.shop.entity.ShopOrder;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.repository.LogisticsCarrierRepository;
import com.team.shop.repository.OrderLogisticsRepository;
import com.team.shop.security.UserIdentity;
import org.springframework.stereotype.Service;

@Service
public class ShippingService {
    private final ChallengeCTransactions transactions;
    private final LogisticsCarrierRepository carriers;
    private final OrderLogisticsRepository logistics;

    public ShippingService(
            ChallengeCTransactions transactions,
            LogisticsCarrierRepository carriers,
            OrderLogisticsRepository logistics) {
        this.transactions = transactions;
        this.carriers = carriers;
        this.logistics = logistics;
    }

    public void createLogistics(ShopOrder order, String carrierCode, String trackingNo) {
        String normalizedCarrierCode = carrierCode == null ? "" : carrierCode.trim();
        String normalizedTrackingNo = trackingNo == null ? "" : trackingNo.trim();
        if (normalizedCarrierCode.isEmpty() || normalizedTrackingNo.isEmpty()) {
            throw new ApiBusinessException(400, 41005, "请选择物流服务商并填写运单号", null);
        }
        if (order.getDeliveryAddress() == null) {
            // AG-044: an Agent order may be paid and prepared without an address, but never shipped without one
            if (order.isAgent()) {
                throw new ApiBusinessException(409, 40941, "订单缺少收货地址，请买家补充后再发货",
                        java.util.Map.of("reason", "ADDRESS_REQUIRED"));
            }
            throw new ApiBusinessException(400, 41007, "请选择收货地址", null);
        }
        LogisticsCarrier carrier = carriers.findById(normalizedCarrierCode)
                .orElseThrow(() -> new ApiBusinessException(
                        400, 41005, "请选择物流服务商并填写运单号", null));
        if (logistics.findByOrderIdWithCarrier(order.getId()).isPresent()) {
            throw ChallengeCTransactions.error(40911, "订单已有物流信息");
        }
        logistics.save(new OrderLogistics(order, carrier, normalizedTrackingNo, transactions.now()));
    }

    public LogisticsResponse correctTrackingNumber(
            Long orderId,
            JsonNode body,
            UserIdentity identity) {
        OrderCancellationService.requireSeller(identity);
        ChallengeBRequestParser.requireObjectWithFields(body, "trackingNo");
        String trackingNo = ChallengeBRequestParser.requireTextField(body, "trackingNo").trim();
        if (trackingNo.isEmpty()) {
            throw new ApiBusinessException(400, 40001, "请填写运单号", null);
        }
        return (LogisticsResponse) transactions.run(orderId, null, order -> {
            if (order.getStatus() == com.team.shop.domain.OrderStatus.CANCELLED) {
                throw ChallengeCTransactions.error(40911, "订单已取消");
            }
            if (order.getStatus() != com.team.shop.domain.OrderStatus.SHIPPED
                    && order.getStatus() != com.team.shop.domain.OrderStatus.COMPLETED) {
                throw ChallengeCTransactions.error(40911, "当前订单状态不可更正运单号");
            }
            OrderLogistics row = logistics.findByOrderIdForUpdate(orderId)
                    .orElseThrow(() -> new NotFoundException("物流信息不存在", 40408));
            transactions.em.refresh(row, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            row.correctTrackingNo(trackingNo, transactions.now());
            return LogisticsResponse.from(row);
        });
    }
}
