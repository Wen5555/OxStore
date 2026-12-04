package com.team.shop.domain;

/** 支付尝试状态；一个订单同一时刻至多一个 PROCESSING（数据库唯一约束兜底），切换渠道使旧尝试 VOIDED。 */
public enum PaymentAttemptStatus {
    PROCESSING,
    SUCCEEDED,
    FAILED,
    VOIDED
}
