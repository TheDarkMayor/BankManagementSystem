package com.banking.dto;

import com.banking.entity.Account;
import com.banking.enums.AccountStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AccountSummary(
        String accountId,
        Long customerId,
        String customerName,
        BigDecimal balance,
        String currency,
        AccountStatus status,
        LocalDateTime updatedAt
) {
    public static AccountSummary from(Account account) {
        return new AccountSummary(
                account.getAccountId(),
                account.getCustomer().getCustomerId(),
                account.getCustomer().getFullName(),
                account.getBalance(),
                account.getCurrency(),
                account.getStatus(),
                account.getUpdatedAt()
        );
    }
}
