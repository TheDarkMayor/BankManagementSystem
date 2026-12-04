package com.banking.service;

import com.banking.dto.TransactionRequest;
import com.banking.enums.TransactionStatus;
import com.banking.exception.AccountNotFoundException;
import com.banking.exception.BankingException;
import com.banking.exception.DuplicateTransactionException;
import com.banking.exception.InvalidTransactionException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditService {

    private static final String SQL_INSERT_AUDIT =
            "INSERT INTO transaction_audit (transaction_id, thread_name, duration_ms, execution_status, created_at) " +
            "VALUES (?, ?, ?, ?, ?)";

    private static final String SQL_INSERT_FAILED_TXN_PG =
            "INSERT INTO bank_transaction " +
            "(transaction_id, type, source_account_id, destination_account_id, amount, status, channel, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (transaction_id) DO NOTHING";

    private static final String SQL_EXISTS_TXN =
            "SELECT COUNT(*) FROM bank_transaction WHERE transaction_id = ?";

    private static final String SQL_INSERT_TXN =
            "INSERT INTO bank_transaction " +
            "(transaction_id, type, source_account_id, destination_account_id, amount, status, channel, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SQL_INSERT_FAILURE =
            "INSERT INTO failed_transaction (transaction_id, error_category, failure_reason, failed_at) " +
            "VALUES (?, ?, ?, ?)";

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    private volatile boolean isPostgres;

    @PostConstruct
    void initDialect() {
        try (Connection conn = dataSource.getConnection()) {
            this.isPostgres = "PostgreSQL".equalsIgnoreCase(conn.getMetaData().getDatabaseProductName());
        } catch (Exception ex) {
            this.isPostgres = false;
        }
    }

    /**
     * Saves an audit record in the active transaction.
     */
    @Transactional
    public void recordAudit(String txId, String threadName,
                            long durationMs, String executionStatus) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update(SQL_INSERT_AUDIT,
                txId, truncate(threadName, 50), durationMs, executionStatus, now);
    }

    /**
     * Records the failed transaction ledger entry, failure details, and audit record
     * in a SEPARATE transaction (REQUIRES_NEW).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(TransactionRequest request,
                              BankingException ex, long durationMs) {
        // On PostgreSQL, bank_transaction enforces FK constraints to account(account_id),
        // chk_txn_account_logic (source <> destination), and chk_txn_amount (amount > 0),
        // so nonexistent accounts or invalid/self-transfer payloads cannot be inserted.
        if (isPostgres && (ex instanceof AccountNotFoundException || ex instanceof InvalidTransactionException)) {
            log.debug("Skipping ledger failure insert for txId={} category={}",
                    request.transactionId(), ex.getCategory());
            return;
        }

        String txId = request.transactionId();
        String channel = request.channel() != null ? request.channel() : "SYSTEM";
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        // For DuplicateTransactionException, the parent bank_transaction row already exists,
        // so we skip inserting into bank_transaction and record directly into failed_transaction & audit.
        if (!(ex instanceof DuplicateTransactionException)) {
            if (isPostgres) {
                jdbcTemplate.update(SQL_INSERT_FAILED_TXN_PG,
                        txId, request.type().name(), request.sourceAccountId(),
                        request.destinationAccountId(), request.amount(),
                        TransactionStatus.FAILED.name(), channel, now);
            } else {
                Integer existing = jdbcTemplate.queryForObject(SQL_EXISTS_TXN, Integer.class, txId);
                if (existing == null || existing == 0) {
                    jdbcTemplate.update(SQL_INSERT_TXN,
                            txId, request.type().name(), request.sourceAccountId(),
                            request.destinationAccountId(), request.amount(),
                            TransactionStatus.FAILED.name(), channel, now);
                }
            }
        }

        jdbcTemplate.update(SQL_INSERT_FAILURE,
                txId, ex.getCategory().name(), ex.getMessage(), now);

        jdbcTemplate.update(SQL_INSERT_AUDIT,
                txId, truncate(Thread.currentThread().getName(), 50), durationMs, "FAILED", now);

        log.debug("Failure recorded for txId={} category={}", txId, ex.getCategory());
    }

    private String truncate(String s, int maxLen) {
        return s != null && s.length() > maxLen ? s.substring(0, maxLen) : s;
    }
}
