package com.team.shop.service;

import com.team.shop.domain.LogisticsStatus;
import com.team.shop.domain.OrderStatus;
import com.team.shop.repository.OrderLogisticsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LogisticsSimulator {
    private static final Logger log = LoggerFactory.getLogger(LogisticsSimulator.class);

    private final ChallengeCTransactions transactions;
    private final OrderLogisticsRepository logistics;

    public LogisticsSimulator(ChallengeCTransactions transactions, OrderLogisticsRepository logistics) {
        this.transactions = transactions;
        this.logistics = logistics;
    }

    @Scheduled(
            initialDelayString = "${shop.challenge-c.logistics-simulator.initial-delay-ms:15000}",
            fixedDelayString = "${shop.challenge-c.logistics-simulator.delay-ms:30000}")
    public void tick() {
        for (Long logisticsId : logistics.findUndeliveredIds(
                LogisticsStatus.DELIVERED, PageRequest.of(0, 100))) {
            try {
                advanceOne(logisticsId);
            } catch (RuntimeException e) {
                log.warn("C logistics progression failed for row {}: {}", logisticsId, e.getMessage(), e);
            }
        }
    }

    private void advanceOne(Long logisticsId) {
        Long orderId = logistics.findOrderIdById(logisticsId).orElse(null);
        if (orderId == null) {
            return;
        }
        transactions.run(orderId, null, order -> {
            if (order.getStatus() != OrderStatus.SHIPPED && order.getStatus() != OrderStatus.COMPLETED) {
                return null;
            }
            var row = logistics.findByIdForUpdate(logisticsId).orElse(null);
            if (row == null) {
                return null;
            }
            transactions.em.refresh(row, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            LogisticsStatus next = nextStatus(row.getStatus());
            if (next != null) {
                var now = transactions.now();
                row.advanceTo(next, now, now);
            }
            return null;
        });
    }

    private LogisticsStatus nextStatus(LogisticsStatus current) {
        if (current == null) {
            return LogisticsStatus.COLLECTED;
        }
        return switch (current) {
            case COLLECTED -> LogisticsStatus.IN_TRANSIT;
            case IN_TRANSIT -> LogisticsStatus.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY -> LogisticsStatus.DELIVERED;
            case DELIVERED -> null;
        };
    }
}
