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
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

/**
 * 售后附件。application 为空表示只是上传暂存（不是售后草稿），可由定时任务清理孤儿文件；提交申请时同事务绑定，
 * 且只能由上传者本人绑定一次（触发器兜底），已绑定的附件不可删除。storageKey 由服务端生成，客户端不能指定磁盘路径，
 * 也不接受图片外链。没有张数、格式或大小的业务上限；contentType/sizeBytes 仅作读取时的展示元数据。
 * 与商品图片（product_image，JPG/PNG、≤5MB、≤9 张）完全独立。
 */
@Entity
@Table(name = "after_sale_attachment", uniqueConstraints = {
        @UniqueConstraint(name = "uk_after_sale_attachment_key", columnNames = "storage_key")})
public class AfterSaleAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploader_customer_id", nullable = false, updatable = false)
    private Customer uploader;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id")
    private AfterSaleApplication application;

    @Column(name = "storage_key", nullable = false, updatable = false, length = 100)
    private String storageKey;

    @Column(name = "original_name", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String originalName;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private LocalDateTime uploadedAt;

    protected AfterSaleAttachment() {
    }

    public AfterSaleAttachment(Customer uploader, String storageKey, String originalName, String contentType,
                               Long sizeBytes, LocalDateTime uploadedAt) {
        this.uploader = uploader;
        this.storageKey = storageKey;
        this.originalName = originalName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.uploadedAt = uploadedAt;
    }

    /** 提交申请时绑定；是否本人上传、是否已被绑定由服务先校验，触发器兜底。 */
    public void bindTo(AfterSaleApplication application) {
        this.application = application;
    }

    public boolean isBound() { return application != null; }

    public Long getId() { return id; }
    public Customer getUploader() { return uploader; }
    public AfterSaleApplication getApplication() { return application; }
    public String getStorageKey() { return storageKey; }
    public String getOriginalName() { return originalName; }
    public String getContentType() { return contentType; }
    public Long getSizeBytes() { return sizeBytes; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
}
