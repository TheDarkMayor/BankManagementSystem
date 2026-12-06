package com.banking.exception;

import com.banking.enums.ErrorCategory;

// Thrown when the source or destination account ID does not exist (mapped to HTTP 404).
// This means the account number is invalid or has been deleted from the system.
public class AccountNotFoundException extends BankingException {

    public AccountNotFoundException(String accountId) {
        super("Account not found: " + accountId, ErrorCategory.ACCOUNT_NOT_FOUND);
    }
}
