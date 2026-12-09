package com.team.shop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.domain.AfterSaleResult;
import com.team.shop.domain.AfterSaleStatus;
import com.team.shop.domain.OrderStatus;
import com.team.shop.domain.RefundSourceType;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.AfterSaleResponse;
import com.team.shop.entity.RefundRecord;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.repository.RefundRecordRepository;
import com.team.shop.security.UserIdentity;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class AfterSaleResultService {
    private final ChallengeCTransactions transactions;
    private final AfterSaleAttachmentRepository attachments;
    private final RefundRecordRepository refunds;

    public AfterSaleResultService(
            ChallengeCTransactions transactions,
            AfterSaleAttachmentRepository attachments,
            RefundRecordRepository refunds) {
        this.transactions = transactions;
        this.attachments = attachments;
        this.refunds = refunds;
    }

    public AfterSaleResponse register(Long id, JsonNode body, UserIdentity identity) {
        OrderCancellationService.requireSeller(identity);
        Long orderId = transactions.tx.execute(status -> transactions.afterSales.findById(id)
                .orElseThrow(() -> new NotFoundException("售后申请不存在", 40407))
                .getOrder()
                .getId());

        return (AfterSaleResponse) transactions.run(orderId, null, order -> {
            var application = transactions.afterSales.findByIdForUpdate(id)
                    .orElseThrow(() -> new NotFoundException("售后申请不存在", 40407));
            if (!application.getOrder().getId().equals(order.getId())) {
                throw new NotFoundException("售后申请不存在", 40407);
            }
            if (application.getStatus() == AfterSaleStatus.PROCESSED) {
                throw ChallengeCTransactions.error(41012, "售后结果已登记");
            }
            if (order.getStatus() != OrderStatus.SHIPPED && order.getStatus() != OrderStatus.COMPLETED) {
                throw ChallengeCTransactions.error(41009, "当前订单状态不可申请售后");
            }

            ChallengeBRequestParser.requireObjectWithFields(body, "result");
            AfterSaleResult result;
            try {
                result = AfterSaleResult.valueOf(ChallengeBRequestParser.requireTextField(body, "result"));
            } catch (IllegalArgumentException e) {
                throw new ApiBusinessException(400, 40002, "售后结果无效", null);
            }

            var processedAt = transactions.now();
            application.registerResult(result, processedAt);
            if (result == AfterSaleResult.RETURN || result == AfterSaleResult.RETURN_REFUND) {
                var productId = application.getOrderItem().getProduct().getId();
                var product = transactions.products.findByIdForUpdate(productId).orElseThrow();
                transactions.em.refresh(product, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
                product.restoreForCancelledOrder(application.getQuantity(), processedAt);
            }

            if (result == AfterSaleResult.REFUND || result == AfterSaleResult.RETURN_REFUND) {
                BigDecimal amount = application.getOrderItem().getUnitPriceSnapshot()
                        .multiply(new BigDecimal(application.getQuantity()));
                refunds.save(new RefundRecord(
                        RefundSourceType.AFTER_SALE, id, order, amount, processedAt));
            }
            transactions.em.flush();
            RefundRecord refund = refunds.findBySourceTypeAndSourceId(RefundSourceType.AFTER_SALE, id)
                    .orElse(null);
            return AfterSaleResponse.from(
                    application,
                    attachments.findByApplicationIdOrderByIdAsc(id),
                    refund);
        });
    }
}
