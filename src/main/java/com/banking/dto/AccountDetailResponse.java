package com.banking.dto;

import com.banking.entity.BankTransaction;

import java.util.List;

// Response object returned by GET /api/accounts/{accountId}.
// Combines the account's summary info with its recent transaction history.
public record AccountDetailResponse(
        AccountSummary account,               // basic account info (balance, status, owner)
        List<BankTransaction> recentTransactions // up to 50 most recent transactions
) {}
