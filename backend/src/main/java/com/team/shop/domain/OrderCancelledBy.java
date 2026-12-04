package com.team.shop.domain;

/** 订单取消发起方；仅 CANCELLED 订单有值。SYSTEM 只用于 C 订单未付满 24 小时的到期取消。 */
public enum OrderCancelledBy {
    CUSTOMER,
    SELLER,
    SYSTEM
}
