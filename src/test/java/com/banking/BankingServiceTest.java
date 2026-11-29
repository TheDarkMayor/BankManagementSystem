package com.banking;

import com.banking.dto.TransactionRequest;
import com.banking.dto.TransactionResult;
import com.banking.entity.Account;
import com.banking.enums.AccountStatus;
import com.banking.enums.TransactionStatus;
import com.banking.enums.TransactionType;
import com.banking.exception.*;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.repository.FailedTransactionRepository;
import com.banking.repository.TransactionAuditRepository;
import com.banking.service.BankingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Banking Service — Happy Path & Edge Cases")
class BankingServiceTest extends BaseIntegrationTest {

    @Autowired private BankingService             bankingService;
    @Autowired private AccountRepository          accountRepository;
    @Autowired private BankTransactionRepository  transactionRepository;
    @Autowired private FailedTransactionRepository failedTxnRepository;
    @Autowired private TransactionAuditRepository  auditRepository;
    @Autowired private TestDataHelper              testDataHelper;

    @BeforeEach
    void setup() {
        auditRepository.deleteAll();
        failedTxnRepository.deleteAll();
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
    }

    // ─────────────────────────────────────────────────────────
    // DEPOSIT
    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("Deposit")
    class DepositTests {

        @Test
        @DisplayName("Happy path — balance increases by exact amount")
        void deposit_happyPath() {
            testDataHelper.createActiveAccount("DEP-001", new BigDecimal("5000.00"));

            TransactionResult result = bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                    null, "DEP-001", new BigDecimal("3000.00"), "TEST"));

            assertThat(result.status()).isEqualTo(TransactionStatus.SUCCESS);

            Account account = accountRepository.findById("DEP-001").orElseThrow();
            assertThat(account.getBalance()).isEqualByComparingTo(new BigDecimal("8000.00"));
        }

        @Test
        @DisplayName("Deposit to INACTIVE account → AccountInactiveException")
        void deposit_inactiveAccount_throws() {
            testDataHelper.createAccount("DEP-INACTIVE-001",
                    new BigDecimal("5000.00"), AccountStatus.INACTIVE);

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, "DEP-INACTIVE-001", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountInactiveException.class);
        }

        @Test
        @DisplayName("Deposit to CLOSED account → AccountInactiveException")
        void deposit_closedAccount_throws() {
            testDataHelper.createAccount("DEP-CLOSED-001",
                    new BigDecimal("0.00"), AccountStatus.CLOSED);

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, "DEP-CLOSED-001", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountInactiveException.class);
        }

        @Test
        @DisplayName("Deposit to nonexistent account → AccountNotFoundException")
        void deposit_nonexistentAccount_throws() {
            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, "GHOST-999", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountNotFoundException.class);
        }

        @Test
        @DisplayName("Deposit with missing destination → InvalidTransactionException")
        void deposit_missingDestination_throws() {
            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, null, new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(InvalidTransactionException.class);
        }

        @Test
        @DisplayName("Deposit creates a ledger entry and audit record")
        void deposit_createsLedgerAndAuditRecords() {
            testDataHelper.createActiveAccount("DEP-AUDIT-001", new BigDecimal("1000.00"));
            String txId = UUID.randomUUID().toString();

            bankingService.processTransaction(new TransactionRequest(
                    txId, TransactionType.DEPOSIT,
                    null, "DEP-AUDIT-001", new BigDecimal("500.00"), "TEST"));

            assertThat(transactionRepository.existsByTransactionId(txId)).isTrue();
            assertThat(auditRepository.count()).isEqualTo(1L);
        }
    }

    // ─────────────────────────────────────────────────────────
    // WITHDRAWAL
    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("Withdrawal")
    class WithdrawalTests {

        @Test
        @DisplayName("Happy path — balance decreases by exact amount")
        void withdrawal_happyPath() {
            testDataHelper.createActiveAccount("WD-001", new BigDecimal("10000.00"));

            TransactionResult result = bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                    "WD-001", null, new BigDecimal("4000.00"), "TEST"));

            assertThat(result.status()).isEqualTo(TransactionStatus.SUCCESS);

            Account account = accountRepository.findById("WD-001").orElseThrow();
            assertThat(account.getBalance()).isEqualByComparingTo(new BigDecimal("6000.00"));
        }

        @Test
        @DisplayName("Withdrawal exceeding balance → InsufficientBalanceException")
        void withdrawal_insufficientBalance_throws() {
            testDataHelper.createActiveAccount("WD-INSUF-001", new BigDecimal("3000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                            "WD-INSUF-001", null, new BigDecimal("5000.00"), "TEST"))
            ).isInstanceOf(InsufficientBalanceException.class);
        }

        @Test
        @DisplayName("Withdrawal of exact balance — succeeds, balance becomes zero")
        void withdrawal_exactBalance_succeeds() {
            testDataHelper.createActiveAccount("WD-EXACT-001", new BigDecimal("5000.00"));

            bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                    "WD-EXACT-001", null, new BigDecimal("5000.00"), "TEST"));

            Account account = accountRepository.findById("WD-EXACT-001").orElseThrow();
            assertThat(account.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("Withdrawal from INACTIVE account → AccountInactiveException")
        void withdrawal_inactiveAccount_throws() {
            testDataHelper.createAccount("WD-INACTIVE-001",
                    new BigDecimal("5000.00"), AccountStatus.INACTIVE);

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                            "WD-INACTIVE-001", null, new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountInactiveException.class);
        }

        @Test
        @DisplayName("Withdrawal from nonexistent account → AccountNotFoundException")
        void withdrawal_nonexistentAccount_throws() {
            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                            "GHOST-999", null, new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountNotFoundException.class);
        }

        @Test
        @DisplayName("Failed withdrawal records failure in failed_transaction table")
        void withdrawal_failure_recordedInFailedTable() {
            testDataHelper.createActiveAccount("WD-FAIL-001", new BigDecimal("100.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                            "WD-FAIL-001", null, new BigDecimal("9999.00"), "TEST"))
            ).isInstanceOf(InsufficientBalanceException.class);

            assertThat(failedTxnRepository.count()).isEqualTo(1L);
            assertThat(auditRepository.count()).isEqualTo(1L);
        }
    }

    // ─────────────────────────────────────────────────────────
    // TRANSFER
    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("Transfer")
    class TransferTests {

        @Test
        @DisplayName("Happy path — source decreases, destination increases by same amount")
        void transfer_happyPath_moneyConserved() {
            testDataHelper.createActiveAccount("TR-SRC-001", new BigDecimal("20000.00"));
            testDataHelper.createActiveAccount("TR-DST-001", new BigDecimal("5000.00"));

            bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.TRANSFER,
                    "TR-SRC-001", "TR-DST-001", new BigDecimal("8000.00"), "TEST"));

            Account src  = accountRepository.findById("TR-SRC-001").orElseThrow();
            Account dest = accountRepository.findById("TR-DST-001").orElseThrow();

            assertThat(src.getBalance()).isEqualByComparingTo(new BigDecimal("12000.00"));
            assertThat(dest.getBalance()).isEqualByComparingTo(new BigDecimal("13000.00"));

            // Total money conserved
            assertThat(src.getBalance().add(dest.getBalance()))
                    .isEqualByComparingTo(new BigDecimal("25000.00"));
        }

        @Test
        @DisplayName("Self-transfer → InvalidTransactionException")
        void transfer_selfTransfer_throws() {
            testDataHelper.createActiveAccount("TR-SELF-001", new BigDecimal("10000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.TRANSFER,
                            "TR-SELF-001", "TR-SELF-001", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(InvalidTransactionException.class);
        }

        @Test
        @DisplayName("Transfer with insufficient source balance → InsufficientBalanceException")
        void transfer_insufficientBalance_throws() {
            testDataHelper.createActiveAccount("TR-INSUF-SRC", new BigDecimal("500.00"));
            testDataHelper.createActiveAccount("TR-INSUF-DST", new BigDecimal("1000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.TRANSFER,
                            "TR-INSUF-SRC", "TR-INSUF-DST", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(InsufficientBalanceException.class);

            // Destination balance must be unchanged
            Account dest = accountRepository.findById("TR-INSUF-DST").orElseThrow();
            assertThat(dest.getBalance()).isEqualByComparingTo(new BigDecimal("1000.00"));
        }

        @Test
        @DisplayName("Transfer to INACTIVE destination → AccountInactiveException")
        void transfer_inactiveDestination_throws() {
            testDataHelper.createActiveAccount("TR-ACT-SRC", new BigDecimal("10000.00"));
            testDataHelper.createAccount("TR-INACT-DST",
                    new BigDecimal("0.00"), AccountStatus.INACTIVE);

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.TRANSFER,
                            "TR-ACT-SRC", "TR-INACT-DST", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountInactiveException.class);

            // Source balance must be unchanged (rollback)
            Account src = accountRepository.findById("TR-ACT-SRC").orElseThrow();
            assertThat(src.getBalance()).isEqualByComparingTo(new BigDecimal("10000.00"));
        }

        @Test
        @DisplayName("Transfer to nonexistent account → AccountNotFoundException")
        void transfer_nonexistentDestination_throws() {
            testDataHelper.createActiveAccount("TR-EXIST-SRC", new BigDecimal("10000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.TRANSFER,
                            "TR-EXIST-SRC", "GHOST-999", new BigDecimal("1000.00"), "TEST"))
            ).isInstanceOf(AccountNotFoundException.class);
        }
    }

    // ─────────────────────────────────────────────────────────
    // INPUT VALIDATION
    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("Input Validation")
    class ValidationTests {

        @Test
        @DisplayName("Zero amount → InvalidTransactionException")
        void zeroAmount_throws() {
            testDataHelper.createActiveAccount("VAL-001", new BigDecimal("5000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, "VAL-001", BigDecimal.ZERO, "TEST"))
            ).isInstanceOf(InvalidTransactionException.class);
        }

        @Test
        @DisplayName("Negative amount → InvalidTransactionException")
        void negativeAmount_throws() {
            testDataHelper.createActiveAccount("VAL-002", new BigDecimal("5000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                            null, "VAL-002", new BigDecimal("-500.00"), "TEST"))
            ).isInstanceOf(InvalidTransactionException.class);
        }

        @Test
        @DisplayName("Blank transaction ID → InvalidTransactionException")
        void blankTransactionId_throws() {
            testDataHelper.createActiveAccount("VAL-003", new BigDecimal("5000.00"));

            assertThatThrownBy(() ->
                    bankingService.processTransaction(new TransactionRequest(
                            "  ", TransactionType.DEPOSIT,
                            null, "VAL-003", new BigDecimal("500.00"), "TEST"))
            ).isInstanceOf(InvalidTransactionException.class);
        }
    }
}
