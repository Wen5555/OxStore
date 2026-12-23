package com.team.shop.entity;

import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.PolicyCategory;
import com.team.shop.exception.BizException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 商家政策知识条目（V15，AG-017）。导购工具只能读 {@code published} 的条目；草稿不得进入回答。
 * {@code version} 每次修改加一（乐观锁），同一分类下标题唯一。维护接口属于 AG-037。
 */
@Entity
@Table(name = "agent_merchant_knowledge",
        uniqueConstraints = @UniqueConstraint(name = "uk_agent_knowledge_title", columnNames = {"category", "title"}),
        indexes = @Index(name = "idx_agent_knowledge_published", columnList = "published, category, id"))
public class MerchantPolicy {
    public static final int MAX_TITLE = 200;
    public static final int MAX_CONTENT = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private PolicyCategory category;

    @Column(nullable = false, length = MAX_TITLE)
    private String title;

    @Column(nullable = false, length = MAX_CONTENT)
    private String content;

    @Column(nullable = false)
    private boolean published;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected MerchantPolicy() {
    }

    public MerchantPolicy(PolicyCategory category, String title, String content, boolean published) {
        if (category == null) throw new BizException("政策分类不能为空");
        this.category = category;
        this.createdAt = BusinessTime.now();
        edit(title, content, published);
    }

    /** 整体更新标题、正文和发布状态。分类不可改：换分类请新建条目。 */
    public void edit(String title, String content, boolean published) {
        this.title = required(title, MAX_TITLE, "政策标题");
        this.content = required(content, MAX_CONTENT, "政策内容");
        this.published = published;
        this.updatedAt = BusinessTime.now();
    }

    private static String required(String value, int max, String name) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > max) {
            throw new BizException(name + "须为 1 到 " + max + " 个字符");
        }
        return text;
    }

    public Long getId() { return id; }
    public PolicyCategory getCategory() { return category; }
    public String getTitle() { return title; }
    public String getContent() { return content; }
    public boolean isPublished() { return published; }
    public long getVersion() { return version == null ? 0 : version; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
