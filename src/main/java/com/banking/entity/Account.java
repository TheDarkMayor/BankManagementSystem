package com.banking.entity;

import com.banking.enums.AccountStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// Maps to the "account" table holding customer balances and account status.
@Entity
@Table(name = "account")
@Getter @Setter @NoArgsConstructor
public class Account {

    @Id
    @Column(name = "account_id", length = 20)
    private String accountId; // primary key (e.g. "BENCH-00001")

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer; // owner of this account

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balance; // current balance; DB CHECK constraint enforces >= 0

    @Column(nullable = false, length = 3)
    private String currency; // 3-letter ISO currency code (e.g. "INR")

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AccountStatus status; // ACTIVE, INACTIVE, or CLOSED

    @Version
    private Long version; // optimistic-locking counter incremented on every balance update

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
