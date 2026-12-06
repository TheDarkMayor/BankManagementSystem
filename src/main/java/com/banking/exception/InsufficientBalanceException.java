package com.banking.exception;

import com.banking.enums.ErrorCategory;

import java.math.BigDecimal;

// Thrown when a withdrawal or transfer exceeds the account's available balance (mapped to HTTP 422).
// The account does not have enough money to cover the requested debit amount.
public class InsufficientBalanceException extends BankingException {

    public InsufficientBalanceException(String accountId, BigDecimal balance, BigDecimal amount) {
        super(String.format("Account %s balance ₹%s insufficient for ₹%s",
                accountId, balance.toPlainString(), amount.toPlainString()),
                ErrorCategory.INSUFFICIENT_FUNDS);
    }
}
