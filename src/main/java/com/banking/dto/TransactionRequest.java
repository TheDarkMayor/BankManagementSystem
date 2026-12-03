package com.banking.dto;

import com.banking.enums.TransactionType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

// The request body sent to POST /api/transactions.
// The client must supply a unique transactionId (UUID) for idempotency —
// re-submitting the same ID will be rejected with HTTP 409.
public record TransactionRequest(
        @NotBlank String transactionId,          // client-generated UUID; used for idempotency
        @NotNull  TransactionType type,          // DEPOSIT, WITHDRAWAL, or TRANSFER
        String sourceAccountId,                  // required for WITHDRAWAL and TRANSFER; null for DEPOSIT
        String destinationAccountId,             // required for DEPOSIT and TRANSFER; null for WITHDRAWAL
        @NotNull @Positive BigDecimal amount,    // must be > 0
        String channel                           // optional label e.g. "WEB_UI", "API", "BENCHMARK"
) {}
