package com.banking;

import com.banking.dto.TransactionRequest;
import com.banking.enums.TransactionType;
import com.banking.simulator.BenchmarkRunner;
import com.banking.simulator.BenchmarkRunner.BenchmarkResult;
import com.banking.simulator.TransactionGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Phase 5: Load Simulator & Benchmark Tests")
class LoadSimulatorTest extends BaseIntegrationTest {

    @Autowired private TransactionGenerator generator;
    @Autowired private BenchmarkRunner benchmarkRunner;

    @Test
    @DisplayName("TransactionGenerator produces deterministic weighted distribution with 2% duplicates & 2% invalid accounts")
    void generator_producesExpectedDistributionAndEdgeCases() {
        List<String> accounts = List.of("ACC-1", "ACC-2", "ACC-3", "ACC-4", "ACC-5");

        List<TransactionRequest> run1 = generator.generate(1_000, accounts);
        List<TransactionRequest> run2 = generator.generate(1_000, accounts);

        assertThat(run1).hasSize(1_000);
        assertThat(run1).isEqualTo(run2);

        long transfers = run1.stream().filter(t -> t.type() == TransactionType.TRANSFER).count();
        long withdrawals = run1.stream().filter(t -> t.type() == TransactionType.WITHDRAWAL).count();
        long deposits = run1.stream().filter(t -> t.type() == TransactionType.DEPOSIT).count();

        assertThat(transfers).isBetween(440L, 560L);
        assertThat(withdrawals).isBetween(240L, 360L);
        assertThat(deposits).isBetween(140L, 260L);

        Set<String> uniqueIds = new HashSet<>();
        long duplicates = run1.stream().filter(t -> !uniqueIds.add(t.transactionId())).count();
        assertThat(duplicates).isBetween(15L, 25L);

        long invalidAccounts = run1.stream()
                .filter(t -> (t.sourceAccountId() != null && t.sourceAccountId().startsWith("INVALID-ACC-"))
                        || (t.destinationAccountId() != null && t.destinationAccountId().startsWith("INVALID-ACC-")))
                .count();
        assertThat(invalidAccounts).isEqualTo(20L);
    }

    @Test
    @DisplayName("BenchmarkRunner executes across 1, 5, 10, 20 threads with clean metrics")
    void benchmarkRunner_executesAcrossThreadCounts() {
        List<BenchmarkResult> results = benchmarkRunner.runFullBenchmarkSuite(200, 1, 5, 10, 20);

        assertThat(results).hasSize(4);
        for (BenchmarkResult r : results) {
            assertThat(r.totalTransactions()).isEqualTo(200);
            assertThat(r.successes() + r.failures()).isEqualTo(200);
            assertThat(r.successes()).isGreaterThan(180);
            assertThat(r.failures()).isGreaterThanOrEqualTo(4); // ~2% duplicates + ~2% invalid accounts
            assertThat(r.elapsedMs()).isPositive();
            assertThat(r.tps()).isPositive();
            assertThat(r.p95LatencyMs()).isGreaterThanOrEqualTo(0L);
            assertThat(r.p99LatencyMs()).isGreaterThanOrEqualTo(r.p95LatencyMs());
        }
    }
}
