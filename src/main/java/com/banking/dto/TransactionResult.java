package com.banking.dto;

import com.banking.enums.TransactionStatus;

// Response returned by POST /api/transactions after processing completes.
public record TransactionResult(
        String transactionId,       // unique ID of the processed transaction
        TransactionStatus status,   // SUCCESS, FAILED, or REJECTED
        String message,             // human-readable outcome summary
        long durationMs             // server-side execution time in milliseconds
) {}
