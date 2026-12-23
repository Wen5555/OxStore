package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** A short-lived login code. Only its password hash is stored. */
@Entity
@Table(name = "phone_verification_code")
public class PhoneVerificationCode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "phone_normalized", nullable = false, length = 11)
    private String phoneNormalized;

    @Column(name = "code_hash", nullable = false, length = 100)
    private String codeHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    protected PhoneVerificationCode() {
    }

    public PhoneVerificationCode(String phoneNormalized, String codeHash, LocalDateTime createdAt,
                                 LocalDateTime expiresAt) {
        this.phoneNormalized = phoneNormalized;
        this.codeHash = codeHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public boolean isUsable(LocalDateTime now, int maxFailedAttempts) {
        return consumedAt == null && expiresAt.isAfter(now) && failedAttempts < maxFailedAttempts;
    }

    public void recordFailure() {
        failedAttempts++;
    }

    public void consume(LocalDateTime now) {
        consumedAt = now;
    }

    public String getCodeHash() { return codeHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
