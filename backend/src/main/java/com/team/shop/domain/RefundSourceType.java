package com.team.shop.domain;

/** 退款来源：整单取消（source_id 为订单 ID）或售后申请（source_id 为申请 ID）。 */
public enum RefundSourceType {
    CANCELLATION,
    AFTER_SALE
}
