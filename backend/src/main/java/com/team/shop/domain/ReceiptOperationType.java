package com.team.shop.domain;

/** 需要请求幂等键的写操作类型，与 operation_receipt.operation_type 一一对应。 */
public enum ReceiptOperationType {
    CART_ADD,
    CHECKOUT,
    MOVE_TO_FAVORITES,
    /** 挑战 C：售后提交（同键同体返回原申请）。支付发起的幂等记录在 payment_attempt 自身。 */
    AFTER_SALE_SUBMIT
}
