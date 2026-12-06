package com.banking.exception;

import com.banking.enums.ErrorCategory;

// Thrown for malformed requests such as non-positive amounts, missing fields, or self-transfers (mapped to HTTP 400).
// These are client-side mistakes — the request cannot be processed as-is.
public class InvalidTransactionException extends BankingException {

    public InvalidTransactionException(String reason) {
        super(reason, ErrorCategory.INVALID_AMOUNT);
    }

    public InvalidTransactionException(String reason, ErrorCategory category) {
        super(reason, category);
    }
}
