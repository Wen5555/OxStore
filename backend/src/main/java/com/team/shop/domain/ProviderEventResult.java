package com.team.shop.domain;

/** 提供方事件被本地订单事务处理后的结论；IGNORED 必须带 ignore_reason（如迟到、已取消、已到期）。 */
public enum ProviderEventResult {
    APPLIED,
    IGNORED
}
