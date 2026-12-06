package com.team.shop.domain;

/** 售后处理结果，登记一次后不可更改；退款仅记账，换货库存净额为 0。 */
public enum AfterSaleResult {
    RETURN,
    REFUND,
    RETURN_REFUND,
    EXCHANGE
}
