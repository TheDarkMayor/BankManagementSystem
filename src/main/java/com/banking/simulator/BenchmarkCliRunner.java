package com.banking.simulator;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * CLI entry point for running the 50,000-transaction benchmark suite against a live database.
 * Activate with: {@code --spring.profiles.active=benchmark}
 */
@Component
@Profile("benchmark")
@RequiredArgsConstructor
public class BenchmarkCliRunner implements CommandLineRunner {

    private final BenchmarkRunner benchmarkRunner;

    @Value("${banking.benchmark.count:50000}")
    private int transactionCount;

    @Override
    public void run(String... args) {
        benchmarkRunner.runFullBenchmarkSuite(transactionCount, 1, 5, 10, 20);
    }
}