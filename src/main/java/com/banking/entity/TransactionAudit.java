package com.banking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Maps to the "transaction_audit" table recording execution metadata (thread, duration, outcome).
@Entity
@Table(name = "transaction_audit")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TransactionAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "audit_id")
    private Long auditId; // auto-generated primary key

    @Column(name = "transaction_id", nullable = false, length = 36)
    private String transactionId; // references bank_transaction(transaction_id)

    @Column(name = "thread_name", length = 50)
    private String threadName; // worker thread that processed the transaction

    @Column(name = "duration_ms")
    private Long durationMs; // execution duration in milliseconds

    @Column(name = "execution_status", length = 10)
    private String executionStatus; // "SUCCESS" or "FAILED"

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }
}
