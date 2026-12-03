package com.banking.dto;

import java.math.BigDecimal;
import java.util.Map;

// Aggregated statistics returned by GET /api/dashboard/summary.
// Used by the admin dashboard to show a system-wide health snapshot.
public record DashboardSummary(
        long totalAccounts,
        long activeAccounts,
        long inactiveAccounts,
        long closedAccounts,
        BigDecimal totalBalance,              // sum of all account balances across the system
        long totalTransactions,               // total rows in the bank_transaction table
        long successfulTransactions,
        long failedTransactions,
        Map<String, Long> failuresByCategory  // e.g. {"INSUFFICIENT_FUNDS": 120, "ACCOUNT_NOT_FOUND": 5}
) {}
