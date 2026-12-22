package com.team.shop.entity;

import com.team.shop.domain.MobilePhones;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "customer")
public class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 20)
    private String phone;

    /** The mobile number this account owns (11 digits), unique; null when it owns none (see MobilePhones). */
    @Column(name = "phone_normalized", unique = true, length = 11)
    private String phoneNormalized;

    @Column(length = 200)
    private String location;

    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;

    protected Customer() {
    }

    public Customer(String username, String passwordHash, String phone, String location, LocalDateTime registeredAt) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.phone = phone;
        this.phoneNormalized = MobilePhones.normalize(phone);
        this.location = location;
        this.registeredAt = registeredAt;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getPhone() { return phone; }
    public String getPhoneNormalized() { return phoneNormalized; }
    public String getLocation() { return location; }
    public LocalDateTime getRegisteredAt() { return registeredAt; }

    public void changePassword(String passwordHash) { this.passwordHash = passwordHash; }
}
