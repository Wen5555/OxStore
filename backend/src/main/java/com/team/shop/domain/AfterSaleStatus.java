package com.team.shop.domain;

/** 售后申请状态，独立于订单主状态；不新增订单终态。 */
public enum AfterSaleStatus {
    PENDING,
    PROCESSED
}
