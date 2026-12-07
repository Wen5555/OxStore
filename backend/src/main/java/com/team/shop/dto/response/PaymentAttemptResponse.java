package com.team.shop.dto.response;

import com.team.shop.entity.PaymentAttempt;

public record PaymentAttemptResponse(
        String attemptId,
        String orderId,
        String method,
        String status,
        String createdAt,
        String finishedAt) {

    public static PaymentAttemptResponse from(PaymentAttempt attempt) {
        return new PaymentAttemptResponse(
                attempt.getId().toString(),
                attempt.getOrder().getId().toString(),
                attempt.getMethod().name(),
                attempt.getStatus().name(),
                attempt.getCreatedAt().toString(),
                attempt.getFinishedAt() == null ? null : attempt.getFinishedAt().toString());
    }
}
