package com.banking;

import com.banking.dto.TransactionRequest;
import com.banking.entity.Account;
import com.banking.enums.TransactionType;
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

@DisplayName("Deadlock Prevention Tests")
class DeadlockPreventionTest extends BaseIntegrationTest {

    @Autowired private BankingService             bankingService;
    @Autowired private AccountRepository          accountRepository;
    @Autowired private BankTransactionRepository  transactionRepository;
    @Autowired private FailedTransactionRepository failedTxnRepository;
    @Autowired private TransactionAuditRepository  auditRepository;
    @Autowired private TestDataHelper              testDataHelper;

    private static final String ACC_A = "DEAD-ACC-A01";
    private static final String ACC_B = "DEAD-ACC-B01";

    @BeforeEach
    void setup() {
        auditRepository.deleteAll();
        failedTxnRepository.deleteAll();
        transactionRepository.deleteAll();
        accountRepository.deleteAll();

        testDataHelper.createActiveAccount(ACC_A, new BigDecimal("50000.00"));
        testDataHelper.createActiveAccount(ACC_B, new BigDecimal("50000.00"));
    }

    // ═══════════════════════════════════════════════════════════
    // THE CLASSIC DEADLOCK SCENARIO
    // Thread1: A → B  (would lock A then B)
    // Thread2: B → A  (would lock B then A)
    // Without ordered locking → DEADLOCK
    // With ordered locking (smaller ID first) → NO DEADLOCK
    // ═══════════════════════════════════════════════════════════
    @Test
    @DisplayName("Opposite-direction transfers (A→B and B→A) must not deadlock")
    void testOppositeDirectionTransfers_noDeadlock() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);

        Future<?> f1 = executor.submit(() -> {
            try { startGate.await(); } catch (InterruptedException e) { return; }
            bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.TRANSFER,
                    ACC_A, ACC_B, new BigDecimal("1000.00"), "TEST"));
        });

        Future<?> f2 = executor.submit(() -> {
            try { startGate.await(); } catch (InterruptedException e) { return; }
            bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.TRANSFER,
                    ACC_B, ACC_A, new BigDecimal("1000.00"), "TEST"));
        });

        startGate.countDown();

        // TimeoutException here means DEADLOCK — test fails with a clear message
        f1.get(10, TimeUnit.SECONDS);
        f2.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        // Both transfers succeed — net balance is conserved
        Account a = accountRepository.findById(ACC_A).orElseThrow();
        Account b = accountRepository.findById(ACC_B).orElseThrow();

        assertThat(a.getBalance().add(b.getBalance()))
                .isEqualByComparingTo(new BigDecimal("100000.00"));
    }

    @Test
    @DisplayName("20 concurrent opposite-direction transfers — no deadlock, money conserved")
    void testHighConcurrencyOppositeTransfers_noDeadlock() throws Exception {
        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final boolean aToB = i % 2 == 0;
            executor.submit(() -> {
                try {
                    startGate.await();
                    String src  = aToB ? ACC_A : ACC_B;
                    String dest = aToB ? ACC_B : ACC_A;
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.TRANSFER,
                            src, dest, new BigDecimal("500.00"), "TEST"));
                    successes.incrementAndGet();
                } catch (Exception ignored) {}
            });
        }

        startGate.countDown();
        executor.shutdown();

        // 10 seconds is generous — deadlock would hang indefinitely
        boolean finished = executor.awaitTermination(10, TimeUnit.SECONDS);
        assertThat(finished).isTrue(); // false = deadlock

        // Total money in the system must be conserved
        Account a = accountRepository.findById(ACC_A).orElseThrow();
        Account b = accountRepository.findById(ACC_B).orElseThrow();
        assertThat(a.getBalance().add(b.getBalance()))
                .isEqualByComparingTo(new BigDecimal("100000.00"));
    }
}
