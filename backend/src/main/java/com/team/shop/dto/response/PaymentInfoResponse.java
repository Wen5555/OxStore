package com.team.shop.dto.response;

public record PaymentInfoResponse(
        String status,
        String method,
        String paidAt,
        PaymentAttemptResponse activeAttempt) {
}
