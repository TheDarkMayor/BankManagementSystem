package com.banking;

import com.banking.dto.TransactionRequest;
import com.banking.entity.Account;
import com.banking.enums.TransactionType;
import com.banking.exception.DuplicateTransactionException;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.repository.FailedTransactionRepository;
import com.banking.repository.TransactionAuditRepository;
import com.banking.service.BankingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Idempotency Tests")
class IdempotencyTest extends BaseIntegrationTest {

    @Autowired private BankingService             bankingService;
    @Autowired private AccountRepository          accountRepository;
    @Autowired private BankTransactionRepository  transactionRepository;
    @Autowired private FailedTransactionRepository failedTxnRepository;
    @Autowired private TransactionAuditRepository  auditRepository;
    @Autowired private TestDataHelper              testDataHelper;

    private static final String ACCOUNT_ID = "IDEM-ACC-001";

    @BeforeEach
    void setup() {
        auditRepository.deleteAll();
        failedTxnRepository.deleteAll();
        transactionRepository.deleteAll();
        accountRepository.deleteAll();

        testDataHelper.createActiveAccount(ACCOUNT_ID, new BigDecimal("10000.00"));
    }

    @Test
    @DisplayName("Duplicate transaction ID on deposit — second attempt rejected, balance credited once")
    void testDuplicateDeposit_secondAttemptRejected() {
        String sharedTxId = "IDEM-TXN-DEPOSIT-001";

        // First attempt — must succeed
        bankingService.processTransaction(new TransactionRequest(
                sharedTxId, TransactionType.DEPOSIT,
                null, ACCOUNT_ID, new BigDecimal("1000.00"), "TEST"));

        // Second attempt with SAME transaction ID — must be rejected
        assertThatThrownBy(() ->
                bankingService.processTransaction(new TransactionRequest(
                        sharedTxId, TransactionType.DEPOSIT,
                        null, ACCOUNT_ID, new BigDecimal("1000.00"), "TEST"))
        ).isInstanceOf(DuplicateTransactionException.class);

        // Balance must reflect exactly ONE deposit, not two
        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();
        assertThat(account.getBalance())
                .isEqualByComparingTo(new BigDecimal("11000.00"));

        // Duplicate failure must be recorded for the UI/admin failure logs
        assertThat(failedTxnRepository.count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Duplicate transaction ID on withdrawal — second attempt rejected, balance debited once")
    void testDuplicateWithdrawal_secondAttemptRejected() {
        String sharedTxId = "IDEM-TXN-WITHDRAW-001";

        bankingService.processTransaction(new TransactionRequest(
                sharedTxId, TransactionType.WITHDRAWAL,
                ACCOUNT_ID, null, new BigDecimal("2000.00"), "TEST"));

        assertThatThrownBy(() ->
                bankingService.processTransaction(new TransactionRequest(
                        sharedTxId, TransactionType.WITHDRAWAL,
                        ACCOUNT_ID, null, new BigDecimal("2000.00"), "TEST"))
        ).isInstanceOf(DuplicateTransactionException.class);

        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();
        assertThat(account.getBalance())
                .isEqualByComparingTo(new BigDecimal("8000.00"));
    }

    @Test
    @DisplayName("Concurrent duplicate submissions — only one persists in the ledger")
    void testConcurrentDuplicates_onlyOneRecordedInLedger() throws Exception {
        String sharedTxId = "IDEM-TXN-CONCURRENT-001";
        int threadCount = 5;

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures  = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startGate.await();
                    bankingService.processTransaction(new TransactionRequest(
                            sharedTxId, TransactionType.DEPOSIT,
                            null, ACCOUNT_ID, new BigDecimal("500.00"), "TEST"));
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
            });
        }

        startGate.countDown();
        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);

        // Exactly one transaction record in the ledger
        assertThat(transactionRepository.count()).isEqualTo(1L);

        // Exactly one success
        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(threadCount - 1);

        // Balance credited exactly once
        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();
        assertThat(account.getBalance())
                .isEqualByComparingTo(new BigDecimal("10500.00"));
    }

    @Test
    @DisplayName("Unique transaction IDs — each processed independently")
    void testUniqueTransactionIds_eachProcessedOnce() {
        for (int i = 0; i < 5; i++) {
            bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.DEPOSIT,
                    null, ACCOUNT_ID, new BigDecimal("1000.00"), "TEST"));
        }

        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();
        assertThat(account.getBalance())
                .isEqualByComparingTo(new BigDecimal("15000.00"));
        assertThat(transactionRepository.count()).isEqualTo(5L);
    }
}
