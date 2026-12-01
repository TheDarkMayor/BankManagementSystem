package com.banking.dto;

import java.math.BigDecimal;
import java.util.Map;

public record DashboardSummary(
        long totalAccounts,
        long activeAccounts,
        long inactiveAccounts,
        long closedAccounts,
        BigDecimal totalBalance,
        long totalTransactions,
        long successfulTransactions,
        long failedTransactions,
        Map<String, Long> failuresByCategory
) {}
