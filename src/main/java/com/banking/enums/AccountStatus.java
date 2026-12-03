package com.banking.enums;

// Lifecycle state of a bank account; only ACTIVE accounts can transact.
public enum AccountStatus {
    ACTIVE,   // open and allowed to deposit, withdraw, or transfer
    INACTIVE, // temporarily frozen; transactions are rejected
    CLOSED    // permanently closed; transactions are rejected
}
