package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 订单固化的收货地址（挑战 C，C-000 §3.1 DeliveryAddress）。下单事务内从地址簿复制，之后与地址簿无任何外键，
 * 改动或删除地址簿不影响既有订单。B、C 订单的地址创建后不可改，数据库触发器 trg_shop_order_guard 拒绝修改；
 * 唯一的例外是 Agent 订单（契约 A，V12）：下单时可以没有地址，发货前补一次完整地址（见 ShopOrder#supplyDeliveryAddress），
 * 所以这里的列允许更新，不变性由领域方法与触发器共同保证。四列全空时，Hibernate 把整个嵌入对象读成 null。
 */
@Embeddable
public class OrderDeliveryAddress {

    @Column(name = "delivery_recipient", columnDefinition = "LONGTEXT")
    private String recipient;

    @Column(name = "delivery_phone", columnDefinition = "LONGTEXT")
    private String phone;

    /** 省市区；可为空（空可选字符串统一转 null） */
    @Column(name = "delivery_region", columnDefinition = "LONGTEXT")
    private String region;

    @Column(name = "delivery_detail", columnDefinition = "LONGTEXT")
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
