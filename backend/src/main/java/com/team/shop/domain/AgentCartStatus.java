package com.team.shop.domain;

/**
 * Agent+ ACP 购物车状态。IN_PROGRESS 可全量替换；CANCELED 为终态，数据库同样拒绝再修改。
 * “过期”不是状态：它由 {@code expires_at} 与当前时间推出，应用对已取消或已过期的购物车一律按不存在处理。
 */
public enum AgentCartStatus {
    IN_PROGRESS,
    CANCELED;

    public boolean isTerminal() {
        return this != IN_PROGRESS;
    }
}
