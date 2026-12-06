package com.banking.exception;

import com.banking.enums.ErrorCategory;

// Thrown when a transactionId was already processed; enforces idempotency (mapped to HTTP 409).
// The client generates a unique transactionId (UUID). Re-submitting the same ID
// is rejected so the same money is never moved twice.
public class DuplicateTransactionException extends BankingException {

    public DuplicateTransactionException(String transactionId) {
        super("Duplicate transaction ID: " + transactionId,
                ErrorCategory.DUPLICATE_TRANSACTION);
    }
}
