package com.team.shop.domain;

/** 订单契约版本。B 为迁移前历史订单（只读保留），C 为挑战 C 起新建订单；不按创建日期推断。 */
public enum ContractVersion {
    B,
    C
}
