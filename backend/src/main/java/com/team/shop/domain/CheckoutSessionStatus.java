package com.team.shop.domain;

/** Agent+ 结算会话状态。IN_PROGRESS 可更新；COMPLETED / CANCELED 为终态，数据库同样拒绝再修改。 */
public enum CheckoutSessionStatus {
    IN_PROGRESS,
    COMPLETED,
    CANCELED;

    public boolean isTerminal() {
        return this != IN_PROGRESS;
    }
}
