package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 客户地址簿条目（C-002）。每位客户至多一个默认地址：数据库用生成列 default_customer_id + 唯一键兜底，
 * 因此切换默认必须先取消旧默认、再设新默认（见 CustomerAddressRepository.clearDefault）。
 * “首条自动成为默认”“删除默认不另选”属于服务规则，由地址服务在客户行锁内实施。
 * 文本列为 LONGTEXT：不设长度、电话格式或数量上限，这些都不是本轮业务限制。
 */
@Entity
@Table(name = "customer_address")
public class CustomerAddress {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String recipient;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String phone;

    @Column(columnDefinition = "LONGTEXT")
    private String region;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String detail;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected CustomerAddress() {
    }

    public CustomerAddress(Customer customer, String recipient, String phone, String region, String detail,
                           boolean defaultAddress, LocalDateTime now) {
        this.customer = customer;
        this.recipient = recipient;
        this.phone = phone;
        this.region = region;
        this.detail = detail;
        this.defaultAddress = defaultAddress;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** 编辑地址内容，不借编辑操作切换默认。 */
    public void edit(String recipient, String phone, String region, String detail, LocalDateTime now) {
        this.recipient = recipient;
        this.phone = phone;
        this.region = region;
        this.detail = detail;
        this.updatedAt = now;
    }

    public void markDefault(boolean value, LocalDateTime now) {
        this.defaultAddress = value;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public Customer getCustomer() { return customer; }
    public String getRecipient() { return recipient; }
    public String getPhone() { return phone; }
    public String getRegion() { return region; }
    public String getDetail() { return detail; }
    public boolean isDefaultAddress() { return defaultAddress; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
