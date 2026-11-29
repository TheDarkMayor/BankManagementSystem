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

@DisplayName("Mandatory: Concurrent Withdrawal Test")
class ConcurrentWithdrawalTest extends BaseIntegrationTest {

    @Autowired private BankingService            bankingService;
    @Autowired private AccountRepository         accountRepository;
    @Autowired private BankTransactionRepository transactionRepository;
    @Autowired private FailedTransactionRepository failedTxnRepository;
    @Autowired private TransactionAuditRepository  auditRepository;
    @Autowired private TestDataHelper             testDataHelper;

    private static final String ACCOUNT_ID = "CONC-ACC-001";

    @BeforeEach
    void setup() {
        // Clean slate before each test
        auditRepository.deleteAll();
        failedTxnRepository.deleteAll();
        transactionRepository.deleteAll();
        accountRepository.deleteAll();

        testDataHelper.createActiveAccount(ACCOUNT_ID, new BigDecimal("10000.00"));
    }

    // ═══════════════════════════════════════════════════════════
    // THE MANDATORY TEST
    // Scenario: ₹10,000 account, two concurrent withdrawals of
    // ₹7,000 and ₹5,000. Total requested = ₹12,000 > balance.
    // Exactly ONE must succeed. Balance must never go negative.
    // ═══════════════════════════════════════════════════════════
    @Test
    @DisplayName("₹10,000 account | concurrent ₹7,000 + ₹5,000 withdrawals | exactly one succeeds")
    void testConcurrentWithdrawals_exactlyOneSucceeds() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1); // forces simultaneous start

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures  = new AtomicInteger(0);

        Future<?> f1 = executor.submit(() -> {
            try {
                startGate.await();
                bankingService.processTransaction(new TransactionRequest(
                        UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                        ACCOUNT_ID, null, new BigDecimal("7000.00"), "TEST"));
                successes.incrementAndGet();
            } catch (Exception e) {
                failures.incrementAndGet();
            }
        });

        Future<?> f2 = executor.submit(() -> {
            try {
                startGate.await();
                bankingService.processTransaction(new TransactionRequest(
                        UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                        ACCOUNT_ID, null, new BigDecimal("5000.00"), "TEST"));
                successes.incrementAndGet();
            } catch (Exception e) {
                failures.incrementAndGet();
            }
        });

        startGate.countDown(); // fire — both threads start simultaneously

        f1.get(10, TimeUnit.SECONDS);
        f2.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        // ── Assertions ──
        assertThat(successes.get()).isEqualTo(1); // exactly one succeeds
        assertThat(failures.get()).isEqualTo(1);  // exactly one fails

        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();

        // Balance must NEVER be negative — the core invariant
        assertThat(account.getBalance())
                .isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // Balance is either ₹3,000 (₹7k went first) or ₹5,000 (₹5k went first)
        assertThat(account.getBalance())
                .isIn(new BigDecimal("3000.00"), new BigDecimal("5000.00"));
    }

    @Test
    @DisplayName("10 concurrent withdrawals on ₹10,000 account — balance never negative")
    void testHighConcurrencyWithdrawals_balanceNeverNegative() throws Exception {
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures  = new AtomicInteger(0);

        // 10 threads each try to withdraw ₹2,000 (total requested = ₹20,000 > ₹10,000)
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startGate.await();
                    bankingService.processTransaction(new TransactionRequest(
                            UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                            ACCOUNT_ID, null, new BigDecimal("2000.00"), "TEST"));
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
            });
        }

        startGate.countDown();
        executor.shutdown();
        executor.awaitTermination(15, TimeUnit.SECONDS);

        Account account = accountRepository.findById(ACCOUNT_ID).orElseThrow();

        // Balance must never go negative regardless of concurrency
        assertThat(account.getBalance())
                .isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // At most 5 can succeed (10000 / 2000 = 5)
        assertThat(successes.get()).isLessThanOrEqualTo(5);

        // Total debited + remaining balance must equal original ₹10,000
        BigDecimal totalDebited = new BigDecimal("2000.00")
                .multiply(BigDecimal.valueOf(successes.get()));
        assertThat(account.getBalance())
                .isEqualByComparingTo(new BigDecimal("10000.00").subtract(totalDebited));
    }
}
