package com.team.shop.domain;

/** 物流状态，独立于订单主状态；null 表示暂无物流跟踪信息。只会向前推进。 */
public enum LogisticsStatus {
    COLLECTED,
    IN_TRANSIT,
    OUT_FOR_DELIVERY,
    DELIVERED
}
