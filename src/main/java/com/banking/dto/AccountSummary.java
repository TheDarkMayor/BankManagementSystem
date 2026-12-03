package com.banking.dto;

import com.banking.entity.Account;
import com.banking.enums.AccountStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// A lightweight read-only view of an Account, safe to send over the API.
// Flattens the Account + Customer relationship into a single flat object.
public record AccountSummary(
        String accountId,
        Long customerId,
        String customerName,   // pulled from the related Customer entity
        BigDecimal balance,
        String currency,
        AccountStatus status,
        LocalDateTime updatedAt
) {
    // Factory method: converts a full Account entity (with its Customer) into this DTO.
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
