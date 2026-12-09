package com.team.shop.domain;

/**
 * 整单履约状态，独立于旧 IntentStatus（不复用 FAILED）。合法流转由订单状态机判定。
 * <p>挑战 C（C-000 §2）追加 PENDING_PAYMENT、PAID：B 订单（contract_version=B）永远不会出现这两个值，
 * 数据库 chk_shop_order_contract 同样拒绝。支付、独立于主状态的物流与售后见各自的枚举。
 */
public enum OrderStatus {
    /** 客户下单；C 订单在建单事务内立即转 PENDING_PAYMENT */
    PLACED,
    /** 待支付（仅 C）：下单成功满 24 小时仍未付则系统取消 */
    PENDING_PAYMENT,
    /** 已支付（仅 C） */
    PAID,
    /** 商家确认 */
    CONFIRMED,
    /** 备货完成 */
    PREPARED,
    /** 开始发货 */
    SHIPPED,
    /** 交易完成（终态） */
    COMPLETED,
    /** 已取消（终态） */
    CANCELLED
}
