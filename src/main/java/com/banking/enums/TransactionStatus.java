package com.banking.enums;

// Final outcome stored in the bank_transaction ledger.
public enum TransactionStatus {
    SUCCESS, // balance updated and committed
    FAILED,  // rolled back due to a business/validation failure
    REJECTED // rejected before processing
}
