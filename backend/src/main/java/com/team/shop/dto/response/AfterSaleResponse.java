package com.team.shop.dto.response;

import com.team.shop.entity.AfterSaleApplication;
import com.team.shop.entity.AfterSaleAttachment;
import com.team.shop.entity.RefundRecord;

import java.util.List;

public record AfterSaleResponse(
        String afterSaleId,
        String orderId,
        String orderNo,
        String orderItemId,
        String productId,
        String productName,
        String customerId,
        String customerName,
        String quantity,
        String title,
        String description,
        List<AttachmentResponse> images,
        String status,
        String submittedAt,
        String result,
        String processedAt,
        RefundResponse refund) {

    public static AfterSaleResponse from(
            AfterSaleApplication application,
            List<AfterSaleAttachment> attachments,
            RefundRecord refund) {
        var item = application.getOrderItem();
        return new AfterSaleResponse(
                application.getId().toString(),
                application.getOrder().getId().toString(),
                application.getOrder().getOrderNo(),
                item.getId().toString(),
                item.getProduct().getId().toString(),
                item.getProductNameSnapshot(),
                application.getCustomer().getId().toString(),
                application.getCustomer().getUsername(),
                application.getQuantity().toString(),
                application.getTitle(),
                application.getDescription(),
                attachments.stream().map(AttachmentResponse::from).toList(),
                application.getStatus().name(),
                application.getSubmittedAt().toString(),
                application.getResult() == null ? null : application.getResult().name(),
                application.getProcessedAt() == null ? null : application.getProcessedAt().toString(),
                refund == null ? null : RefundResponse.from(refund));
    }
}
