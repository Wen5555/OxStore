package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

/**
 * A historic number that may not be attributed automatically (written by the V14 migration, resolved by a person with
 * SQL; see docs/iteration-agent/migrations.md). The application only reads it.
 */
@Entity
@Table(name = "customer_phone_conflict",
        uniqueConstraints = @UniqueConstraint(columnNames = {"phone_normalized", "customer_id"}))
public class CustomerPhoneConflict {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "phone_normalized", nullable = false, length = 11)
    private String phoneNormalized;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(nullable = false, length = 20)
    private String reason;

    @Column(name = "detected_at", nullable = false)
    private LocalDateTime detectedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;

    protected CustomerPhoneConflict() {
    }

    public CustomerPhoneConflict(String phoneNormalized, Long customerId, String reason, LocalDateTime detectedAt) {
        this.phoneNormalized = phoneNormalized;
        this.customerId = customerId;
        this.reason = reason;
        this.detectedAt = detectedAt;
    }

    public void resolve(LocalDateTime at, String note) {
        this.resolvedAt = at;
        this.resolutionNote = note;
    }
}
