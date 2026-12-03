package com.banking.controller;

import com.banking.dto.DashboardSummary;
import com.banking.enums.AccountStatus;
import com.banking.enums.TransactionStatus;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.repository.FailedTransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin-only endpoint that aggregates system-wide statistics for the dashboard.
 * Access is restricted to ADMIN role by the AuthInterceptor.
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final FailedTransactionRepository failedTxnRepository;

    /**
     * GET /api/dashboard/summary
     * Returns a single JSON object with:
     * - Account counts (total, active, inactive, closed) and total balance
     * - Transaction counts (total, successful, failed)
     * - Failure breakdown grouped by error category (e.g. INSUFFICIENT_FUNDS: 42)
     */
    @GetMapping("/summary")
    public ResponseEntity<DashboardSummary> getSummary() {
        // Count accounts by each status
        long active   = accountRepository.countByStatus(AccountStatus.ACTIVE);
        long inactive = accountRepository.countByStatus(AccountStatus.INACTIVE);
        long closed   = accountRepository.countByStatus(AccountStatus.CLOSED);

        long successful = transactionRepository.countByStatus(TransactionStatus.SUCCESS);
        long failed     = failedTxnRepository.count();

        // Build an ordered map of failure category → count (e.g. INSUFFICIENT_FUNDS → 120)
        Map<String, Long> failuresByCategory = new LinkedHashMap<>();
        for (Object[] row : failedTxnRepository.countByErrorCategory()) {
            failuresByCategory.put(row[0].toString(), ((Number) row[1]).longValue());
        }

        return ResponseEntity.ok(new DashboardSummary(
                active + inactive + closed,
                active,
                inactive,
                closed,
                accountRepository.sumTotalBalance(),
                transactionRepository.count(),
                successful,
                failed,
                failuresByCategory
        ));
    }
}
