package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 物流服务商字典（GET /logistics/carriers 的数据来源）。商家发货只能选编码，名称不可手填；
 * 预置项由迁移写入（SF 顺丰、ZTO 中通、YTO 圆通、STO 申通、YD 韵达），后续增项只需插入新行。
 */
@Entity
@Table(name = "logistics_carrier")
public class LogisticsCarrier {

    @Id
    @Column(length = 20)
    private String code;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected LogisticsCarrier() {
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public int getSortOrder() { return sortOrder; }
}
