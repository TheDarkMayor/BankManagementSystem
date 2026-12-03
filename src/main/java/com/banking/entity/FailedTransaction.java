package com.banking.entity;

import com.banking.enums.ErrorCategory;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Maps to the "failed_transaction" table storing structured failure reasons for diagnostics.
@Entity
@Table(name = "failed_transaction")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FailedTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "failure_id")
    private Long failureId; // auto-generated primary key

    @Column(name = "transaction_id", nullable = false, length = 36)
    private String transactionId; // references bank_transaction(transaction_id)

    @Enumerated(EnumType.STRING)
    @Column(name = "error_category", nullable = false, length = 30)
    private ErrorCategory errorCategory; // standardized failure reason

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason; // detailed error message

    @Column(name = "failed_at", nullable = false, updatable = false)
    private LocalDateTime failedAt; // timestamp when the failure was recorded

    @PrePersist
    protected void onCreate() {
        this.failedAt = LocalDateTime.now();
    }
}
