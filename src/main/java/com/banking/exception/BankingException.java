package com.banking.exception;

import com.banking.enums.ErrorCategory;
import lombok.Getter;

// Base class for all business/domain exceptions thrown during transaction processing.
// Every subclass carries an ErrorCategory so the failure can be:
//   1. Saved to the failed_transaction table for auditing
//   2. Mapped to a consistent HTTP error code by GlobalExceptionHandler
@Getter
public abstract class BankingException extends RuntimeException {

    private final ErrorCategory category; // standardized failure category for audit & API responses

    protected BankingException(String message, ErrorCategory category) {
        super(message);
        this.category = category;
    }
}
