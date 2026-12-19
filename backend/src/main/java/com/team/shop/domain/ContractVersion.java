package com.team.shop.domain;

/**
 * 订单契约版本。B 为迁移前历史订单（只读保留），C 为挑战 C 起新建的 Web 订单，A 为 Agent+ 结算创建的订单；不按创建日期推断。
 * A 与 C 的生命周期相同（支付、24 小时未付到期、取消、退款、售后），区别是 A 可以没有收货地址下单、之后补一次，
 * 且必须来自唯一的结算会话（V12，数据库同样约束）。
 */
public enum ContractVersion {
    B,
    C,
    A
}
