package com.banking.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// Configures the shared thread pool used by the benchmark simulator.
// Values are read from application.yml so they can be tuned without recompiling.
@Configuration
public class ThreadPoolConfig {

    // Creates a named ExecutorService bean that other components can inject.
    @Bean(name = "transactionExecutor")
    public ExecutorService transactionExecutor(
            // Minimum number of threads kept alive even when idle
            @Value("${banking.thread-pool.core-size:10}") int coreSize,
            // Maximum number of threads allowed to run at the same time
            @Value("${banking.thread-pool.max-size:10}") int maxSize,
            // How many tasks can wait in the queue before backpressure kicks in
            @Value("${banking.thread-pool.queue-capacity:5000}") int queueCapacity) {

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                coreSize,
                maxSize,
                60L, TimeUnit.SECONDS,           // idle threads beyond coreSize are killed after 60 s
                new ArrayBlockingQueue<>(queueCapacity), // bounded queue — prevents unbounded memory growth
                new CustomThreadFactory("txn-worker-"),  // gives threads readable names
                new ThreadPoolExecutor.CallerRunsPolicy() // if queue is full, the calling thread runs the task itself (backpressure)
        );

        return executor;
    }
}
