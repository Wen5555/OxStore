package com.team.shop.domain;

/** 退款记录只有“已原路退回”的记账状态，不调用真实资金通道。 */
public enum RefundStatus {
    REFUNDED
}
