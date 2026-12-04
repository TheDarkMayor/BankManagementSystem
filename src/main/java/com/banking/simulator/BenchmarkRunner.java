package com.banking.simulator;

import com.banking.config.CustomThreadFactory;
import com.banking.dto.TransactionRequest;
import com.banking.enums.AccountStatus;
import com.banking.service.BankingService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executes pre-generated transaction workloads across configurable thread counts
 * and captures throughput (TPS) and latency percentiles (avg, p95, p99).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class BenchmarkRunner {

    public static final int DEFAULT_TRANSACTION_COUNT = 50_000;
    private static final int[] DEFAULT_THREAD_COUNTS = {1, 5, 10, 20};
    private static final int SEED_ACCOUNT_COUNT = 200;

    private final BankingService bankingService;
    private final TransactionGenerator generator;
    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    private volatile boolean isPostgres;

    @PostConstruct
    void initDialect() {
        try (Connection conn = dataSource.getConnection()) {
            this.isPostgres = "PostgreSQL".equalsIgnoreCase(conn.getMetaData().getDatabaseProductName());
        } catch (Exception ex) {
            this.isPostgres = false;
        }
    }

    public record BenchmarkResult(
            int threadCount,
            int totalTransactions,
            int successes,
            int failures,
            long elapsedMs,
            double tps,
            double avgLatencyMs,
            long p95LatencyMs,
            long p99LatencyMs
    ) {}

    /**
     * Runs the supplied transactions concurrently using {@code threadCount} worker threads. Thread Executor
     */
    public BenchmarkResult runBenchmark(List<TransactionRequest> transactions, int threadCount) {
        if (transactions == null || transactions.isEmpty()) {
            return new BenchmarkResult(threadCount, 0, 0, 0, 0L, 0.0, 0.0, 0L, 0L);
        }

        ExecutorService executor = Executors.newFixedThreadPool(
                threadCount, new CustomThreadFactory("bench-worker-"));

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);
        long[] latenciesNs = new long[transactions.size()];
        List<Future<?>> futures = new ArrayList<>(transactions.size());

        long startNanos = System.nanoTime();
        try {
            for (int i = 0; i < transactions.size(); i++) {
                final int index = i;
                final TransactionRequest tx = transactions.get(i);
                futures.add(executor.submit(() -> {
                    long txStart = System.nanoTime();
                    try {
                        bankingService.processTransaction(tx);
                        successes.incrementAndGet();
                    } catch (Exception e) {
                        failures.incrementAndGet();
                    } finally {
                        latenciesNs[index] = System.nanoTime() - txStart;
                    }
                }));
            }

            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Benchmark interrupted", e);
                } catch (ExecutionException ignored) {
                    // Exceptions inside tasks are accounted for via failures counter
                }
            }
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        long elapsedMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        double tps = transactions.size() / (elapsedMs / 1000.0);

        Arrays.sort(latenciesNs);
        double avgLatencyMs = Arrays.stream(latenciesNs).average().orElse(0.0) / 1_000_000.0;
        long p95LatencyMs = percentileMs(latenciesNs, 0.95);
        long p99LatencyMs = percentileMs(latenciesNs, 0.99);

        return new BenchmarkResult(
                threadCount,
                transactions.size(),
                successes.get(),
                failures.get(),
                elapsedMs,
                tps,
                avgLatencyMs,
                p95LatencyMs,
                p99LatencyMs
        );
    }

    /**
     * Runs the full 50,000-transaction benchmark suite across 1, 5, 10, and 20 threads.
     */
    public List<BenchmarkResult> runFullBenchmarkSuite() {
        return runFullBenchmarkSuite(DEFAULT_TRANSACTION_COUNT, DEFAULT_THREAD_COUNTS);
    }

    /**
     * Runs the benchmark suite for the specified transaction count and thread counts,
     * resetting and seeding the database before each run for a fair comparison.
     */
    public List<BenchmarkResult> runFullBenchmarkSuite(int transactionCount, int... threadCounts) {
        List<BenchmarkResult> results = new ArrayList<>(threadCounts.length);

        log.info("==========================================================");
        log.info("        BANKING TRANSACTION BENCHMARK SUITE");
        log.info("==========================================================");

        for (int tc : threadCounts) {
            resetAndSeedDatabase(SEED_ACCOUNT_COUNT);
            List<TransactionRequest> transactions = generator.generate(transactionCount);

            log.info("Starting benchmark: {} threads, {} transactions...", tc, transactions.size());
            BenchmarkResult result = runBenchmark(transactions, tc);
            results.add(result);

            log.info("Result [{} threads] -> total={}, success={}, failed={}, elapsed={}ms, TPS={}, avg={}ms, p95={}ms, p99={}ms",
                    result.threadCount(),
                    result.totalTransactions(),
                    result.successes(),
                    result.failures(),
                    result.elapsedMs(),
                    String.format("%.2f", result.tps()),
                    String.format("%.2f", result.avgLatencyMs()),
                    result.p95LatencyMs(),
                    result.p99LatencyMs());
        }

        printSummaryTable(results);
        return results;
    }

    /**
     * Clears transaction/audit/account/customer tables and seeds fresh active accounts
     * with ample initial balances so each benchmark run starts from an identical state.
     */
    public void resetAndSeedDatabase(int accountCount) {
        transactionTemplate.executeWithoutResult(status -> {
            if (isPostgres) {
                jdbcTemplate.execute(
                        "TRUNCATE TABLE transaction_audit, failed_transaction, bank_transaction, account, customer RESTART IDENTITY CASCADE");
            } else {
                jdbcTemplate.update("DELETE FROM transaction_audit");
                jdbcTemplate.update("DELETE FROM failed_transaction");
                jdbcTemplate.update("DELETE FROM bank_transaction");
                jdbcTemplate.update("DELETE FROM account");
                jdbcTemplate.update("DELETE FROM customer");
            }

            Timestamp now = Timestamp.valueOf(LocalDateTime.now());

            List<Object[]> customerRows = new ArrayList<>(accountCount);
            for (int i = 1; i <= accountCount; i++) {
                customerRows.add(new Object[]{
                        String.format("BENCH-NAT-%05d", i),
                        "Benchmark Customer " + i,
                        now
                });
            }
            jdbcTemplate.batchUpdate(
                    "INSERT INTO customer (national_id, full_name, created_at) VALUES (?, ?, ?)",
                    customerRows);

            List<Long> customerIds = jdbcTemplate.queryForList(
                    "SELECT customer_id FROM customer WHERE national_id LIKE 'BENCH-NAT-%' ORDER BY customer_id ASC",
                    Long.class);

            BigDecimal initialBalance = new BigDecimal("500000.00");
            List<Object[]> accountRows = new ArrayList<>(accountCount);
            for (int i = 0; i < accountCount; i++) {
                accountRows.add(new Object[]{
                        String.format("BENCH-%05d", i + 1),
                        customerIds.get(i),
                        initialBalance,
                        "INR",
                        AccountStatus.ACTIVE.name(),
                        0L,
                        now,
                        now
                });
            }
            jdbcTemplate.batchUpdate(
                    "INSERT INTO account (account_id, customer_id, balance, currency, status, version, created_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    accountRows);
        });
    }

    private long percentileMs(long[] sortedLatenciesNs, double percentile) {
        int idx = Math.min(
                sortedLatenciesNs.length - 1,
                (int) Math.ceil(percentile * sortedLatenciesNs.length) - 1
        );
        return sortedLatenciesNs[Math.max(0, idx)] / 1_000_000L;
    }

    private void printSummaryTable(List<BenchmarkResult> results) {
        log.info("--------------------------------------------------------------------------------");
        log.info(String.format("%-8s | %-10s | %-9s | %-8s | %-10s | %-10s | %-8s",
                "Threads", "Total", "Success", "Failed", "Elapsed(ms)", "TPS", "p95(ms)"));
        log.info("--------------------------------------------------------------------------------");
        for (BenchmarkResult r : results) {
            log.info(String.format("%-8d | %-10d | %-9d | %-8d | %-11d | %-10.2f | %-8d",
                    r.threadCount(), r.totalTransactions(), r.successes(), r.failures(),
                    r.elapsedMs(), r.tps(), r.p95LatencyMs()));
        }
        log.info("--------------------------------------------------------------------------------");
    }
}
