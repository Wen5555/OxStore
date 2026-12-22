package com.team.shop.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One row per mobile number, only ever inserted and locked: the mutex for "who owns this number". */
@Entity
@Table(name = "phone_identity_lock")
public class PhoneIdentityLock {
    @Id
    @Column(name = "phone_normalized", length = 11)
    private String phoneNormalized;

    protected PhoneIdentityLock() {
    }
}
