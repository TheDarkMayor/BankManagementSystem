package com.banking.service;

import com.banking.dto.TransactionRequest;
import com.banking.dto.TransactionResult;
import com.banking.enums.AccountStatus;
import com.banking.enums.ErrorCategory;
import com.banking.enums.TransactionStatus;
import com.banking.exception.*;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Core ACID transaction processor for DEPOSIT, WITHDRAWAL, and TRANSFER operations.
 *
 * <p>On PostgreSQL, delegates to a self-bootstrapped 1-round-trip PL/pgSQL function
 * ({@code process_banking_tx}); on H2/other databases, executes an equivalent
 * {@link JdbcTemplate} + {@link TransactionTemplate} sequence.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BankingService {

    private static final String SQL_CREATE_PROCESS_TX_PROC = """
            CREATE OR REPLACE FUNCTION process_banking_tx(
                p_tx_id        VARCHAR(36),
                p_type         VARCHAR(12),
                p_src_id       VARCHAR(20),
                p_dest_id      VARCHAR(20),
                p_amount       NUMERIC(15, 2),
                p_channel      VARCHAR(10),
                p_thread_name  VARCHAR(50),
                p_now          TIMESTAMP
            )
            RETURNS TABLE(
                err_code     VARCHAR(30),
                err_account  VARCHAR(20),
                err_status   VARCHAR(10),
                err_balance  NUMERIC(15, 2)
            )
            LANGUAGE plpgsql
            AS $$
            DECLARE
                v_start      TIMESTAMPTZ := clock_timestamp();
                v_first_id   VARCHAR(20);
                v_second_id  VARCHAR(20);
                v_bal1       NUMERIC(15, 2);
                v_stat1      VARCHAR(10);
                v_bal2       NUMERIC(15, 2);
                v_stat2      VARCHAR(10);
                v_src_bal    NUMERIC(15, 2);
                v_src_stat   VARCHAR(10);
                v_dest_stat  VARCHAR(10);
                v_dur_ms     BIGINT;
            BEGIN
                IF p_type = 'DEPOSIT' THEN
                    UPDATE account
                    SET balance = balance + p_amount, version = version + 1, updated_at = p_now
                    WHERE account_id = p_dest_id AND status = 'ACTIVE';

                    IF NOT FOUND THEN
                        SELECT status INTO v_dest_stat FROM account WHERE account_id = p_dest_id;
                        IF NOT FOUND THEN
                            RETURN QUERY SELECT 'ACCOUNT_NOT_FOUND'::VARCHAR(30), p_dest_id, NULL::VARCHAR(10), NULL::NUMERIC(15,2);
                            RETURN;
                        ELSE
                            RETURN QUERY SELECT 'ACCOUNT_INACTIVE'::VARCHAR(30), p_dest_id, v_dest_stat, NULL::NUMERIC(15,2);
                            RETURN;
                        END IF;
                    END IF;

                ELSIF p_type = 'WITHDRAWAL' THEN
                    UPDATE account
                    SET balance = balance - p_amount, version = version + 1, updated_at = p_now
                    WHERE account_id = p_src_id AND status = 'ACTIVE' AND balance >= p_amount;

                    IF NOT FOUND THEN
                        SELECT balance, status INTO v_src_bal, v_src_stat FROM account WHERE account_id = p_src_id;
                        IF NOT FOUND THEN
                            RETURN QUERY SELECT 'ACCOUNT_NOT_FOUND'::VARCHAR(30), p_src_id, NULL::VARCHAR(10), NULL::NUMERIC(15,2);
                            RETURN;
                        ELSIF v_src_stat <> 'ACTIVE' THEN
                            RETURN QUERY SELECT 'ACCOUNT_INACTIVE'::VARCHAR(30), p_src_id, v_src_stat, NULL::NUMERIC(15,2);
                            RETURN;
                        ELSE
                            RETURN QUERY SELECT 'INSUFFICIENT_BALANCE'::VARCHAR(30), p_src_id, v_src_stat, v_src_bal;
                            RETURN;
                        END IF;
                    END IF;

                ELSIF p_type = 'TRANSFER' THEN
                    IF p_src_id = p_dest_id THEN
                        RETURN QUERY SELECT 'SELF_TRANSFER'::VARCHAR(30), p_src_id, NULL::VARCHAR(10), NULL::NUMERIC(15,2);
                        RETURN;
                    END IF;

                    IF p_src_id COLLATE "C" < p_dest_id COLLATE "C" THEN
                        v_first_id := p_src_id;
                        v_second_id := p_dest_id;
                    ELSE
                        v_first_id := p_dest_id;
                        v_second_id := p_src_id;
                    END IF;

                    SELECT balance, status INTO v_bal1, v_stat1
                    FROM account WHERE account_id = v_first_id FOR UPDATE;
                    IF NOT FOUND THEN
                        RETURN QUERY SELECT 'ACCOUNT_NOT_FOUND'::VARCHAR(30), v_first_id, NULL::VARCHAR(10), NULL::NUMERIC(15,2);
                        RETURN;
                    END IF;

                    SELECT balance, status INTO v_bal2, v_stat2
                    FROM account WHERE account_id = v_second_id FOR UPDATE;
                    IF NOT FOUND THEN
                        RETURN QUERY SELECT 'ACCOUNT_NOT_FOUND'::VARCHAR(30), v_second_id, NULL::VARCHAR(10), NULL::NUMERIC(15,2);
                        RETURN;
                    END IF;

                    IF v_first_id = p_src_id THEN
                        v_src_bal := v_bal1; v_src_stat := v_stat1; v_dest_stat := v_stat2;
                    ELSE
                        v_src_bal := v_bal2; v_src_stat := v_stat2; v_dest_stat := v_stat1;
                    END IF;

                    IF v_src_stat <> 'ACTIVE' THEN
                        RETURN QUERY SELECT 'ACCOUNT_INACTIVE'::VARCHAR(30), p_src_id, v_src_stat, NULL::NUMERIC(15,2);
                        RETURN;
                    END IF;
                    IF v_dest_stat <> 'ACTIVE' THEN
                        RETURN QUERY SELECT 'ACCOUNT_INACTIVE'::VARCHAR(30), p_dest_id, v_dest_stat, NULL::NUMERIC(15,2);
                        RETURN;
                    END IF;
                    IF v_src_bal < p_amount THEN
                        RETURN QUERY SELECT 'INSUFFICIENT_BALANCE'::VARCHAR(30), p_src_id, v_src_stat, v_src_bal;
                        RETURN;
                    END IF;

                    UPDATE account
                    SET balance = CASE WHEN account_id = p_src_id THEN balance - p_amount ELSE balance + p_amount END,
                        version = version + 1,
                        updated_at = p_now
                    WHERE account_id IN (v_first_id, v_second_id);
                END IF;

                INSERT INTO bank_transaction
                    (transaction_id, type, source_account_id, destination_account_id, amount, status, channel, created_at)
                VALUES
                    (p_tx_id, p_type, p_src_id, p_dest_id, p_amount, 'SUCCESS', p_channel, p_now);

                v_dur_ms := GREATEST(0, (EXTRACT(EPOCH FROM (clock_timestamp() - v_start)) * 1000)::BIGINT);

                INSERT INTO transaction_audit
                    (transaction_id, thread_name, duration_ms, execution_status, created_at)
                VALUES
                    (p_tx_id, LEFT(p_thread_name, 50), v_dur_ms, 'SUCCESS', p_now);

                RETURN QUERY SELECT 'OK'::VARCHAR(30), NULL::VARCHAR(20), NULL::VARCHAR(10), NULL::NUMERIC(15,2);
            END;
            $$;
            """;

    private static final String SQL_CALL_PROCESS_TX_PROC =
            "SELECT err_code, err_account, err_status, err_balance FROM process_banking_tx(?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SQL_DEPOSIT =
            "UPDATE account SET balance = balance + ?, version = version + 1, updated_at = ? " +
            "WHERE account_id = ? AND status = 'ACTIVE'";

    private static final String SQL_WITHDRAWAL =
            "UPDATE account SET balance = balance - ?, version = version + 1, updated_at = ? " +
            "WHERE account_id = ? AND status = 'ACTIVE' AND balance >= ?";

    private static final String SQL_SELECT_ACCOUNT =
            "SELECT balance, status FROM account WHERE account_id = ?";

    private static final String SQL_LOCK_PAIR =
            "SELECT account_id, balance, status FROM account WHERE account_id IN (?, ?) ORDER BY account_id ASC FOR UPDATE";

    private static final String SQL_UPDATE_ACCOUNT_DELTA =
            "UPDATE account SET balance = balance + ?, version = version + 1, updated_at = ? WHERE account_id = ?";

    private static final String SQL_INSERT_TRANSACTION =
            "INSERT INTO bank_transaction " +
            "(transaction_id, type, source_account_id, destination_account_id, amount, status, channel, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SQL_INSERT_AUDIT =
            "INSERT INTO transaction_audit (transaction_id, thread_name, duration_ms, execution_status, created_at) " +
            "VALUES (?, ?, ?, ?, ?)";

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    private volatile boolean usePostgresStoredProc;

    private record AccountRow(String accountId, BigDecimal balance, AccountStatus status) {}

    private record ProcOutcome(String errCode, String errAccount, String errStatus, BigDecimal errBalance) {}

    @PostConstruct
    void initDatabasePath() {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if ("PostgreSQL".equalsIgnoreCase(product)) {
                jdbcTemplate.execute(SQL_CREATE_PROCESS_TX_PROC);
                this.usePostgresStoredProc = true;
                log.info("BankingService initialized PostgreSQL 1-round-trip PL/pgSQL path");
            }
        } catch (Exception ex) {
            log.warn("Falling back to multi-statement JDBC path: {}", ex.getMessage());
            this.usePostgresStoredProc = false;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // PUBLIC ENTRY POINT
    // Uses either the 1-round-trip PostgreSQL stored function (single
    // implicit ACID transaction) or TransactionTemplate on H2/other DBs.
    // ═══════════════════════════════════════════════════════════
    public TransactionResult processTransaction(TransactionRequest request) {
        long startNanos = System.nanoTime();
        String txId = request.transactionId();

        MDC.put("txId", txId);
        MDC.put("txType", request.type().name());

        try {
            // ── Step 1: Input validation (before acquiring a DB connection) ──
            validateRequest(request);

            TransactionResult result = usePostgresStoredProc
                    ? executeViaPostgresProc(request, startNanos)
                    : executeViaJdbcTemplate(request, startNanos);

            log.info("Transaction completed in {}ms", result.durationMs());
            return result;

        } catch (DataIntegrityViolationException ex) {
            // Duplicate transaction_id PK violation — main transaction already rolled back
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            DuplicateTransactionException dupEx = new DuplicateTransactionException(txId);
            auditService.recordFailure(request, dupEx, durationMs);

            log.warn("Transaction failed: {} ({}ms)", dupEx.getMessage(), durationMs);
            throw dupEx;

        } catch (BankingException ex) {
            // ── Step 5: Record failure in separate transaction ──
            // Main transaction has already rolled back and released its connection.
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            auditService.recordFailure(request, ex, durationMs);

            log.warn("Transaction failed: category={} ({}ms)", ex.getCategory(), durationMs);
            throw ex;

        } finally {
            MDC.clear(); // always clean up — thread pool reuses threads
        }
    }

    private TransactionResult executeViaPostgresProc(TransactionRequest request, long startNanos) {
        String txId = request.transactionId();
        String channel = request.channel() != null ? request.channel() : "SYSTEM";
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        ProcOutcome outcome = jdbcTemplate.query(
                SQL_CALL_PROCESS_TX_PROC,
                ps -> {
                    ps.setString(1, txId);
                    ps.setString(2, request.type().name());
                    ps.setString(3, request.sourceAccountId());
                    ps.setString(4, request.destinationAccountId());
                    ps.setBigDecimal(5, request.amount());
                    ps.setString(6, channel);
                    ps.setString(7, Thread.currentThread().getName());
                    ps.setTimestamp(8, now);
                },
                rs -> {
                    if (!rs.next()) {
                        return null;
                    }
                    return new ProcOutcome(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getBigDecimal(4));
                });

        if (outcome == null) {
            throw new IllegalStateException("process_banking_tx returned no result for txId=" + txId);
        }

        switch (outcome.errCode()) {
            case "OK" -> {
                long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
                return new TransactionResult(txId, TransactionStatus.SUCCESS,
                        "Transaction processed", durationMs);
            }
            case "ACCOUNT_NOT_FOUND" -> throw new AccountNotFoundException(outcome.errAccount());
            case "ACCOUNT_INACTIVE" -> throw new AccountInactiveException(
                    outcome.errAccount(), AccountStatus.valueOf(outcome.errStatus()));
            case "INSUFFICIENT_BALANCE" -> throw new InsufficientBalanceException(
                    outcome.errAccount(), outcome.errBalance(), request.amount());
            case "SELF_TRANSFER" -> throw new InvalidTransactionException(
                    "Cannot transfer to the same account", ErrorCategory.SELF_TRANSFER);
            default -> throw new IllegalStateException("Unexpected err_code: " + outcome.errCode());
        }
    }

    private TransactionResult executeViaJdbcTemplate(TransactionRequest request, long startNanos) {
        String txId = request.transactionId();
        return transactionTemplate.execute(status -> {
            Timestamp now = Timestamp.valueOf(LocalDateTime.now());

            switch (request.type()) {
                case DEPOSIT    -> processDeposit(request, now);
                case WITHDRAWAL -> processWithdrawal(request, now);
                case TRANSFER   -> processTransfer(request, now);
            }

            saveLedgerEntry(request, TransactionStatus.SUCCESS, now);

            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            jdbcTemplate.update(SQL_INSERT_AUDIT,
                    txId, Thread.currentThread().getName(), durationMs, "SUCCESS", now);

            return new TransactionResult(txId, TransactionStatus.SUCCESS,
                    "Transaction processed", durationMs);
        });
    }

    // ═══════════════════════════════════════════════════════════
    // DEPOSIT — credit money into a destination account
    // ═══════════════════════════════════════════════════════════
    private void processDeposit(TransactionRequest request, Timestamp now) {
        String destId = request.destinationAccountId();

        int updated = jdbcTemplate.update(SQL_DEPOSIT, request.amount(), now, destId);
        if (updated == 0) {
            throwFailureForAccount(destId, null);
        }

        log.debug("DEPOSIT completed for account={}", maskAccountId(destId));
    }

    // ═══════════════════════════════════════════════════════════
    // WITHDRAWAL — debit money from a source account
    // ═══════════════════════════════════════════════════════════
    private void processWithdrawal(TransactionRequest request, Timestamp now) {
        String srcId = request.sourceAccountId();

        int updated = jdbcTemplate.update(SQL_WITHDRAWAL, request.amount(), now, srcId, request.amount());
        if (updated == 0) {
            throwFailureForAccount(srcId, request.amount());
        }

        log.debug("WITHDRAWAL completed for account={}", maskAccountId(srcId));
    }

    // ═══════════════════════════════════════════════════════════
    // TRANSFER — debit source, credit destination
    //
    // CRITICAL: ORDERED LOCK ACQUISITION prevents deadlocks.
    // ═══════════════════════════════════════════════════════════
    private void processTransfer(TransactionRequest request, Timestamp now) {
        String srcId  = request.sourceAccountId();
        String destId = request.destinationAccountId();

        if (srcId.equals(destId)) {
            throw new InvalidTransactionException(
                    "Cannot transfer to the same account",
                    ErrorCategory.SELF_TRANSFER);
        }

        String firstId  = srcId.compareTo(destId) < 0 ? srcId  : destId;
        String secondId = srcId.compareTo(destId) < 0 ? destId : srcId;

        List<AccountRow> rows = jdbcTemplate.query(
                SQL_LOCK_PAIR,
                (rs, rowNum) -> new AccountRow(
                        rs.getString("account_id"),
                        rs.getBigDecimal("balance"),
                        AccountStatus.valueOf(rs.getString("status"))),
                firstId, secondId);

        AccountRow first = null;
        AccountRow second = null;
        for (AccountRow row : rows) {
            if (firstId.equals(row.accountId())) {
                first = row;
            } else if (secondId.equals(row.accountId())) {
                second = row;
            }
        }

        if (first == null) {
            throw new AccountNotFoundException(firstId);
        }
        if (second == null) {
            throw new AccountNotFoundException(secondId);
        }

        AccountRow source = firstId.equals(srcId) ? first : second;
        AccountRow dest   = firstId.equals(srcId) ? second : first;

        validateAccountActive(source);
        validateAccountActive(dest);
        validateSufficientBalance(source, request.amount());

        BigDecimal firstDelta  = firstId.equals(srcId) ? request.amount().negate() : request.amount();
        BigDecimal secondDelta = firstId.equals(srcId) ? request.amount() : request.amount().negate();

        jdbcTemplate.batchUpdate(SQL_UPDATE_ACCOUNT_DELTA, List.of(
                new Object[]{firstDelta, now, firstId},
                new Object[]{secondDelta, now, secondId}
        ));

        log.debug("TRANSFER completed: {} → {}", maskAccountId(srcId), maskAccountId(destId));
    }

    private void throwFailureForAccount(String accountId, BigDecimal requiredAmount) {
        List<AccountRow> rows = jdbcTemplate.query(
                SQL_SELECT_ACCOUNT,
                (rs, rowNum) -> new AccountRow(
                        accountId,
                        rs.getBigDecimal("balance"),
                        AccountStatus.valueOf(rs.getString("status"))),
                accountId);

        if (rows.isEmpty()) {
            throw new AccountNotFoundException(accountId);
        }

        AccountRow account = rows.get(0);
        validateAccountActive(account);
        if (requiredAmount != null) {
            validateSufficientBalance(account, requiredAmount);
        }
    }

    // ═══════════════════════════════════════════════════════════
    // VALIDATION HELPERS
    // ═══════════════════════════════════════════════════════════
    private void validateRequest(TransactionRequest request) {
        if (request.transactionId() == null || request.transactionId().isBlank()) {
            throw new InvalidTransactionException("Transaction ID is required");
        }
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionException("Amount must be positive");
        }
        switch (request.type()) {
            case DEPOSIT -> {
                if (request.destinationAccountId() == null || request.destinationAccountId().isBlank())
                    throw new InvalidTransactionException("Destination account required for DEPOSIT");
            }
            case WITHDRAWAL -> {
                if (request.sourceAccountId() == null || request.sourceAccountId().isBlank())
                    throw new InvalidTransactionException("Source account required for WITHDRAWAL");
            }
            case TRANSFER -> {
                if (request.sourceAccountId() == null || request.sourceAccountId().isBlank()
                        || request.destinationAccountId() == null || request.destinationAccountId().isBlank())
                    throw new InvalidTransactionException("Both source and destination required for TRANSFER");
            }
        }
    }

    private void validateAccountActive(AccountRow account) {
        if (account.status() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException(account.accountId(), account.status());
        }
    }

    private void validateSufficientBalance(AccountRow account, BigDecimal amount) {
        if (account.balance().compareTo(amount) < 0) {
            throw new InsufficientBalanceException(
                    account.accountId(), account.balance(), amount);
        }
    }

    private void saveLedgerEntry(TransactionRequest request, TransactionStatus status, Timestamp now) {
        jdbcTemplate.update(
                SQL_INSERT_TRANSACTION,
                request.transactionId(),
                request.type().name(),
                request.sourceAccountId(),
                request.destinationAccountId(),
                request.amount(),
                status.name(),
                request.channel() != null ? request.channel() : "SYSTEM",
                now
        );
    }

    private String maskAccountId(String accountId) {
        if (accountId == null || accountId.length() <= 4) {
            return "****";
        }
        return "****" + accountId.substring(accountId.length() - 4);
    }
}
