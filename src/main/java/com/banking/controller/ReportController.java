package com.banking.controller;

import com.banking.dto.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;

/**
 * Admin-only analytics controller exposing the 5 SQL reports from
 * {@code src/main/resources/reports/}. Access is restricted to ADMIN by {@code AuthInterceptor}.
 */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final JdbcTemplate jdbcTemplate;

    public record TopAccountRow(
            String accountId,
            String customerName,
            long transactionCount,
            BigDecimal totalVolume
    ) {}

    public record FailureReasonRow(
            String errorCategory,
            long failureCount,
            BigDecimal percentage,
            Timestamp firstOccurrence,
            Timestamp latestOccurrence
    ) {}

    public record DailyTypeRow(
            String transactionDate,
            String transactionType,
            long totalCount,
            BigDecimal totalAmount,
            BigDecimal averageAmount,
            BigDecimal minAmount,
            BigDecimal maxAmount
    ) {}

    public record AccountAboveNRow(
            String accountId,
            String customerName,
            BigDecimal currentBalance,
            String accountStatus,
            long transactionCount
    ) {}

    public record CustomerHistoryRow(
            String transactionId,
            Timestamp createdAt,
            String type,
            String sourceAccountId,
            String destinationAccountId,
            BigDecimal amount,
            String status,
            String channel,
            String direction
    ) {}

    /**
     * Report 1: Top 10 Accounts by Transaction Volume.
     */
    @GetMapping("/top-accounts")
    public ResponseEntity<List<TopAccountRow>> getTopAccounts() {
        String sql = """
                WITH account_transactions AS (
                    SELECT source_account_id AS account_id, amount
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
                    UNION ALL
                    SELECT destination_account_id AS account_id, amount
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
                )
                SELECT
                    at.account_id,
                    c.full_name           AS customer_name,
                    COUNT(*)              AS transaction_count,
                    SUM(at.amount)        AS total_volume
                FROM account_transactions at
                JOIN account a  ON at.account_id = a.account_id
                JOIN customer c ON a.customer_id = c.customer_id
                GROUP BY at.account_id, c.full_name
                ORDER BY total_volume DESC
                LIMIT 10
                """;

        List<TopAccountRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new TopAccountRow(
                rs.getString("account_id"),
                rs.getString("customer_name"),
                rs.getLong("transaction_count"),
                rs.getBigDecimal("total_volume")
        ));
        return ResponseEntity.ok(rows);
    }

    /**
     * Report 2: Failed Transactions Grouped by Reason.
     */
    @GetMapping("/failures-by-reason")
    public ResponseEntity<List<FailureReasonRow>> getFailuresByReason() {
        String sql = """
                SELECT
                    ft.error_category,
                    COUNT(*)                           AS failure_count,
                    ROUND(COUNT(*) * 100.0 /
                          SUM(COUNT(*)) OVER (), 2)    AS percentage,
                    MIN(ft.failed_at)                  AS first_occurrence,
                    MAX(ft.failed_at)                  AS latest_occurrence
                FROM failed_transaction ft
                GROUP BY ft.error_category
                ORDER BY failure_count DESC
                """;

        List<FailureReasonRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new FailureReasonRow(
                rs.getString("error_category"),
                rs.getLong("failure_count"),
                rs.getBigDecimal("percentage"),
                rs.getTimestamp("first_occurrence"),
                rs.getTimestamp("latest_occurrence")
        ));
        return ResponseEntity.ok(rows);
    }

    /**
     * Report 3: Daily Transaction Amount by Transaction Type.
     */
    @GetMapping("/daily-by-type")
    public ResponseEntity<List<DailyTypeRow>> getDailyByType() {
        String sql = """
                SELECT
                    CAST(bt.created_at AS DATE)    AS transaction_date,
                    bt.type                        AS transaction_type,
                    COUNT(*)                       AS total_count,
                    SUM(bt.amount)                 AS total_amount,
                    ROUND(AVG(bt.amount), 2)       AS average_amount,
                    MIN(bt.amount)                 AS min_amount,
                    MAX(bt.amount)                 AS max_amount
                FROM bank_transaction bt
                WHERE bt.status = 'SUCCESS'
                GROUP BY CAST(bt.created_at AS DATE), bt.type
                ORDER BY transaction_date DESC, total_amount DESC
                """;

        List<DailyTypeRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new DailyTypeRow(
                String.valueOf(rs.getDate("transaction_date")),
                rs.getString("transaction_type"),
                rs.getLong("total_count"),
                rs.getBigDecimal("total_amount"),
                rs.getBigDecimal("average_amount"),
                rs.getBigDecimal("min_amount"),
                rs.getBigDecimal("max_amount")
        ));
        return ResponseEntity.ok(rows);
    }

    /**
     * Report 4: Accounts with More Than N Transactions (paginated).
     */
    @GetMapping("/accounts-above-n")
    public ResponseEntity<PagedResponse<AccountAboveNRow>> getAccountsAboveN(
            @RequestParam(defaultValue = "400") int minTransactions,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        int threshold = Math.max(0, minTransactions);
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        int offset = safePage * safeSize;

        String countSql = """
                WITH account_transactions AS (
                    SELECT source_account_id AS account_id
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
                    UNION ALL
                    SELECT destination_account_id AS account_id
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
                )
                SELECT COUNT(*) FROM (
                    SELECT account_id
                    FROM account_transactions
                    GROUP BY account_id
                    HAVING COUNT(*) > ?
                ) sub
                """;
        Long totalObj = jdbcTemplate.queryForObject(countSql, Long.class, threshold);
        long totalElements = totalObj != null ? totalObj : 0L;

        String sql = """
                WITH account_transactions AS (
                    SELECT source_account_id AS account_id, transaction_id
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
                    UNION ALL
                    SELECT destination_account_id AS account_id, transaction_id
                    FROM bank_transaction
                    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
                )
                SELECT
                    a.account_id,
                    c.full_name              AS customer_name,
                    a.balance                AS current_balance,
                    a.status                 AS account_status,
                    COUNT(*)                 AS transaction_count
                FROM account a
                JOIN customer c            ON a.customer_id = c.customer_id
                JOIN account_transactions at ON a.account_id = at.account_id
                GROUP BY a.account_id, c.full_name, a.balance, a.status
                HAVING COUNT(*) > ?
                ORDER BY transaction_count DESC, a.account_id ASC
                LIMIT ? OFFSET ?
                """;

        List<AccountAboveNRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new AccountAboveNRow(
                rs.getString("account_id"),
                rs.getString("customer_name"),
                rs.getBigDecimal("current_balance"),
                rs.getString("account_status"),
                rs.getLong("transaction_count")
        ), threshold, safeSize, offset);

        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        return ResponseEntity.ok(new PagedResponse<>(rows, safePage, safeSize, totalElements, totalPages));
    }

    /**
     * Report 5: Complete Transaction History for a Customer (paginated).
     */
    @GetMapping("/customer-history")
    public ResponseEntity<PagedResponse<CustomerHistoryRow>> getCustomerHistory(
            @RequestParam(defaultValue = "1") long customerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        int offset = safePage * safeSize;

        String countSql = """
                WITH customer_accounts AS (
                    SELECT account_id
                    FROM account
                    WHERE customer_id = ?
                )
                SELECT
                    (SELECT COUNT(*) FROM bank_transaction bt
                     WHERE bt.source_account_id IN (SELECT account_id FROM customer_accounts))
                    +
                    (SELECT COUNT(*) FROM bank_transaction bt
                     WHERE bt.destination_account_id IN (SELECT account_id FROM customer_accounts))
                """;
        Long totalObj = jdbcTemplate.queryForObject(countSql, Long.class, customerId);
        long totalElements = totalObj != null ? totalObj : 0L;

        String sql = """
                WITH customer_accounts AS (
                    SELECT account_id
                    FROM account
                    WHERE customer_id = ?
                )
                SELECT
                    bt.transaction_id,
                    bt.created_at,
                    bt.type,
                    bt.source_account_id,
                    bt.destination_account_id,
                    bt.amount,
                    bt.status,
                    bt.channel,
                    'DEBIT' AS direction
                FROM bank_transaction bt
                WHERE bt.source_account_id IN (SELECT account_id FROM customer_accounts)
                UNION ALL
                SELECT
                    bt.transaction_id,
                    bt.created_at,
                    bt.type,
                    bt.source_account_id,
                    bt.destination_account_id,
                    bt.amount,
                    bt.status,
                    bt.channel,
                    'CREDIT' AS direction
                FROM bank_transaction bt
                WHERE bt.destination_account_id IN (SELECT account_id FROM customer_accounts)
                ORDER BY created_at DESC, transaction_id ASC
                LIMIT ? OFFSET ?
                """;

        List<CustomerHistoryRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new CustomerHistoryRow(
                rs.getString("transaction_id"),
                rs.getTimestamp("created_at"),
                rs.getString("type"),
                rs.getString("source_account_id"),
                rs.getString("destination_account_id"),
                rs.getBigDecimal("amount"),
                rs.getString("status"),
                rs.getString("channel"),
                rs.getString("direction")
        ), customerId, safeSize, offset);

        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        return ResponseEntity.ok(new PagedResponse<>(rows, safePage, safeSize, totalElements, totalPages));
    }
}
