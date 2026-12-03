package com.banking.config;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

// A custom ThreadFactory that gives every new thread a meaningful name like "txn-worker-1".
// Named threads make it much easier to read thread dumps and logs during debugging.
public class CustomThreadFactory implements ThreadFactory {

    // Thread-safe counter so each thread gets a unique number (1, 2, 3, ...)
    private final AtomicInteger counter = new AtomicInteger(1);

    // Prefix added to every thread name (e.g. "txn-worker-" or "bench-worker-")
    private final String prefix;

    public CustomThreadFactory(String prefix) {
        this.prefix = prefix;
    }

    @Override
    public Thread newThread(Runnable r) {
        // Name the thread e.g. "txn-worker-1", "txn-worker-2", etc.
        Thread t = new Thread(r, prefix + counter.getAndIncrement());
        // Non-daemon: the JVM will wait for this thread to finish before shutting down.
        // This prevents transactions from being cut off mid-flight on app shutdown.
        t.setDaemon(false);
        return t;
    }
}
