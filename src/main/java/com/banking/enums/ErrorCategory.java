package com.banking.enums;

// Standardized failure reasons stored in failed_transaction and returned in API errors.
public enum ErrorCategory {
    INSUFFICIENT_FUNDS,    // account balance is lower than requested debit
    ACCOUNT_NOT_FOUND,     // source or destination account does not exist
    ACCOUNT_INACTIVE,      // account is INACTIVE or CLOSED
    DUPLICATE_TRANSACTION, // transactionId was already processed
    INVALID_AMOUNT,        // missing/blank transactionId or non-positive amount
    SELF_TRANSFER,         // source and destination accounts are the same
    INTERNAL_ERROR         // unexpected system or database error
}
