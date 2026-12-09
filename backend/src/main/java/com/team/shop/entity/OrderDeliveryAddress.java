package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 订单固化的收货地址（挑战 C，C-000 §3.1 DeliveryAddress）。下单事务内从地址簿复制，之后与地址簿无任何外键，
 * 改动或删除地址簿不影响既有订单；列全部不可更新，数据库触发器 trg_shop_order_guard 同样拒绝修改。
 * B 订单四列全空，Hibernate 此时把整个嵌入对象读成 null。
 */
@Embeddable
public class OrderDeliveryAddress {

    @Column(name = "delivery_recipient", updatable = false, columnDefinition = "LONGTEXT")
    private String recipient;

    @Column(name = "delivery_phone", updatable = false, columnDefinition = "LONGTEXT")
    private String phone;

    /** 省市区；可为空（空可选字符串统一转 null） */
    @Column(name = "delivery_region", updatable = false, columnDefinition = "LONGTEXT")
    private String region;

    @Column(name = "delivery_detail", updatable = false, columnDefinition = "LONGTEXT")
    private String detail;

    protected OrderDeliveryAddress() {
    }

    public OrderDeliveryAddress(String recipient, String phone, String region, String detail) {
        this.recipient = recipient;
        this.phone = phone;
        this.region = region;
        this.detail = detail;
    }

    /** 由地址簿条目复制一份快照。 */
    public static OrderDeliveryAddress copyOf(CustomerAddress address) {
        return new OrderDeliveryAddress(address.getRecipient(), address.getPhone(),
                address.getRegion(), address.getDetail());
    }

    public String getRecipient() { return recipient; }
    public String getPhone() { return phone; }
    public String getRegion() { return region; }
    public String getDetail() { return detail; }
}
