package com.banking.simulator;

import lombok.RequiredArgsConstructor;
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

    @Override
    public void run(String... args) {
        benchmarkRunner.runFullBenchmarkSuite();
    }
}