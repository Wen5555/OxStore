package com.team.shop.service;

import com.team.shop.dto.response.LogisticsCarrierResponse;
import com.team.shop.dto.response.LogisticsResponse;
import com.team.shop.entity.ShopOrder;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.repository.LogisticsCarrierRepository;
import com.team.shop.repository.OrderLogisticsRepository;
import com.team.shop.repository.ShopOrderRepository;
import com.team.shop.security.CustomerAccess;
import com.team.shop.security.UserIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class LogisticsService {
    private final CustomerAccess customerAccess;
    private final ShopOrderRepository orders;
    private final LogisticsCarrierRepository carriers;
    private final OrderLogisticsRepository logistics;

    public LogisticsService(
            CustomerAccess customerAccess,
            ShopOrderRepository orders,
            LogisticsCarrierRepository carriers,
            OrderLogisticsRepository logistics) {
        this.customerAccess = customerAccess;
        this.orders = orders;
        this.carriers = carriers;
        this.logistics = logistics;
    }

    @Transactional(readOnly = true)
    public List<LogisticsCarrierResponse> carriers(UserIdentity identity) {
        requireCustomerOrSeller(identity);
        return carriers.findAllByOrderBySortOrderAscCodeAsc().stream()
                .map(LogisticsCarrierResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public LogisticsResponse getMine(Long orderId) {
        Long customerId = customerAccess.requireCustomerId();
        ShopOrder order = findOrder(orderId);
        if (!order.getCustomer().getId().equals(customerId)) {
            throw new ApiBusinessException(403, 40302, "无权操作", null);
        }
        return logisticsFor(order);
    }

    @Transactional(readOnly = true)
    public LogisticsResponse getAny(Long orderId, UserIdentity identity) {
        OrderCancellationService.requireSeller(identity);
        return logisticsFor(findOrder(orderId));
    }

    private LogisticsResponse logisticsFor(ShopOrder order) {
        if (!order.isChallengeC()) {
            throw ChallengeCTransactions.error(40911, "历史B订单只读");
        }
        if (order.getStatus() == com.team.shop.domain.OrderStatus.CANCELLED) {
            throw ChallengeCTransactions.error(40911, "订单已取消");
        }
        if (order.getStatus() != com.team.shop.domain.OrderStatus.SHIPPED
                && order.getStatus() != com.team.shop.domain.OrderStatus.COMPLETED) {
            throw ChallengeCTransactions.error(41008, "订单尚未发货，暂无物流信息");
        }
        return logistics.findByOrderIdWithCarrier(order.getId())
                .map(LogisticsResponse::from)
                .orElseThrow(() -> ChallengeCTransactions.error(41008, "订单尚未发货，暂无物流信息"));
    }

    private ShopOrder findOrder(Long orderId) {
        return orders.findByIdWithItems(orderId)
                .orElseThrow(() -> new NotFoundException("订单不存在", 40405));
    }

    private void requireCustomerOrSeller(UserIdentity identity) {
        if (identity == null) {
            customerAccess.requireCustomerId();
        }
        if (!"CUSTOMER".equals(identity.role()) && !"SELLER".equals(identity.role())) {
            throw new ApiBusinessException(403, 40301, "无此权限", null);
        }
    }
}
