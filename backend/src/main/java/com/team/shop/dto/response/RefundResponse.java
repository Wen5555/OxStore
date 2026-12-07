package com.team.shop.dto.response;

import com.team.shop.entity.RefundRecord;

public record RefundResponse(
        String refundId,
        String source,
        String sourceId,
        String amount,
        String status,
        String refundedAt,
        String description) {

    public static RefundResponse from(RefundRecord refund) {
        return new RefundResponse(
                refund.getId().toString(),
                refund.getSourceType().name(),
                refund.getSourceId().toString(),
                refund.getAmount().toPlainString(),
                refund.getStatus().name(),
                refund.getRefundedAt().toString(),
                "原路退回");
    }
}
