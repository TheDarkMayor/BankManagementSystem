package com.banking.exception;

import com.banking.enums.AccountStatus;
import com.banking.enums.ErrorCategory;

// Thrown when a transaction targets an INACTIVE or CLOSED account (mapped to HTTP 422).
public class AccountInactiveException extends BankingException {

    public AccountInactiveException(String accountId, AccountStatus status) {
        super(String.format("Account %s is %s", accountId, status),
                ErrorCategory.ACCOUNT_INACTIVE);
    }
}
