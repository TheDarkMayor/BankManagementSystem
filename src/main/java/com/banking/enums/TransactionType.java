package com.banking.enums;

// Supported monetary operations.
public enum TransactionType {
    DEPOSIT,    // credit money into destinationAccountId
    WITHDRAWAL, // debit money from sourceAccountId
    TRANSFER    // move money atomically from sourceAccountId to destinationAccountId
}
