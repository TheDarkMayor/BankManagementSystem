package com.banking.exception;

import com.banking.enums.ErrorCategory;
import lombok.Getter;

// Base class for all business/domain exceptions thrown during transaction processing.
// Each subclass carries an ErrorCategory so failures can be persisted and mapped to HTTP codes.
@Getter
public abstract class BankingException extends RuntimeException {

    private final ErrorCategory category; // standardized failure category for audit & API responses

    protected BankingException(String message, ErrorCategory category) {
        super(message);
        this.category = category;
    }
}
