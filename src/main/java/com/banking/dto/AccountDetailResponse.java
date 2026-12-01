package com.banking.dto;

import com.banking.entity.BankTransaction;

import java.util.List;

public record AccountDetailResponse(
        AccountSummary account,
        List<BankTransaction> recentTransactions
) {}
