package com.banking.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Maps domain and database constraint exceptions to consistent HTTP status codes
 * without exposing sensitive account balances or raw SQL details in logs.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(InsufficientBalanceException.class)
    public ResponseEntity<Map<String, Object>> handleInsufficientBalance(
            InsufficientBalanceException ex) {
        log.warn("Transaction rejected: category={}", ex.getCategory());
        return ResponseEntity.status(422).body(errorBody(ex));
    }

    @ExceptionHandler(DuplicateTransactionException.class)
    public ResponseEntity<Map<String, Object>> handleDuplicate(
            DuplicateTransactionException ex) {
        log.warn("Duplicate transaction rejected: category={}", ex.getCategory());
        return ResponseEntity.status(409).body(errorBody(ex));
    }

    @ExceptionHandler(AccountNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            AccountNotFoundException ex) {
        log.warn("Account not found: category={}", ex.getCategory());
        return ResponseEntity.status(404).body(errorBody(ex));
    }

    @ExceptionHandler(AccountInactiveException.class)
    public ResponseEntity<Map<String, Object>> handleInactive(
            AccountInactiveException ex) {
        log.warn("Account inactive: category={}", ex.getCategory());
        return ResponseEntity.status(422).body(errorBody(ex));
    }

    @ExceptionHandler(InvalidTransactionException.class)
    public ResponseEntity<Map<String, Object>> handleInvalid(
            InvalidTransactionException ex) {
        log.warn("Invalid transaction: category={}", ex.getCategory());
        return ResponseEntity.status(400).body(errorBody(ex));
    }

    @ExceptionHandler(BankingException.class)
    public ResponseEntity<Map<String, Object>> handleBankingException(
            BankingException ex) {
        log.error("Banking error: category={}", ex.getCategory());
        return ResponseEntity.status(400).body(errorBody(ex));
    }

    // Tier-2 idempotency: DB primary key violation on bank_transaction
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDuplicateKey(
            DataIntegrityViolationException ex) {
        if (ex.getMessage() != null && ex.getMessage().contains("bank_transaction_pkey")) {
            log.warn("Database-level duplicate rejection (bank_transaction_pkey)");
            return ResponseEntity.status(409).body(Map.of(
                    "error", "DUPLICATE_TRANSACTION",
                    "message", "Transaction already processed (DB constraint)"
            ));
        }
        Throwable root = ex.getMostSpecificCause();
        String sqlState = (root instanceof java.sql.SQLException sqlEx) ? sqlEx.getSQLState() : "N/A";
        String constraint = (root instanceof org.postgresql.util.PSQLException psqlEx
                && psqlEx.getServerErrorMessage() != null)
                ? psqlEx.getServerErrorMessage().getConstraint()
                : "N/A";
        log.error("Data integrity violation: {} (sqlState={}, constraint={})",
                root.getClass().getSimpleName(), sqlState, constraint);
        return ResponseEntity.status(409).body(Map.of(
                "error", "DATA_INTEGRITY_VIOLATION",
                "message", "A data constraint was violated"
        ));
    }

    private Map<String, Object> errorBody(BankingException ex) {
        return Map.of(
                "error", ex.getCategory().name(),
                "message", ex.getMessage()
        );
    }
}
