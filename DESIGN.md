# System Design Document

## 1. Concurrency Strategy & Deadlock Prevention

### Why Pessimistic Locking (`SELECT ... FOR UPDATE`)
Under high contention on shared accounts (e.g., concurrent withdrawals or transfers), optimistic locking (`@Version`) triggers frequent `OptimisticLockException` retries and wasted work. Instead, [AccountRepository.findByIdForUpdate](src/main/java/com/banking/repository/AccountRepository.java) uses `LockModeType.PESSIMISTIC_WRITE`, serializing mutations per account row at the database level.

### Ordered Lock Acquisition
Opposite-direction transfers (`A → B` and `B → A`) would deadlock if each thread locked its source account first. [BankingService.processTransfer](src/main/java/com/banking/service/BankingService.java) orders locks lexicographically (`firstId < secondId`):

```mermaid
sequenceDiagram
    participant T1 as Thread 1 (A → B)
    participant T2 as Thread 2 (B → A)
    participant DB as PostgreSQL

    T1->>DB: SELECT ... FOR UPDATE (ACC-A)
    T2->>DB: SELECT ... FOR UPDATE (ACC-A) [waits]
    T1->>DB: SELECT ... FOR UPDATE (ACC-B)
    T1->>DB: UPDATE balances & COMMIT (releases ACC-A, ACC-B)
    DB-->>T2: Acquires ACC-A
    T2->>DB: SELECT ... FOR UPDATE (ACC-B)
    T2->>DB: UPDATE balances & COMMIT
```

---

## 2. Two-Tier Idempotency

1. **Tier 1 (Application Layer)**: `transactionRepository.existsByTransactionId(txId)` fast-fails sequential duplicates with `DuplicateTransactionException` (HTTP `409`).
2. **Tier 2 (Database Primary Key)**: Concurrent duplicates can pass Tier 1 simultaneously before either commits. [BankTransaction](src/main/java/com/banking/entity/BankTransaction.java) implements `Persistable<String>` (with `isNew = true` for new instances) and [BankingService.saveLedgerEntry](src/main/java/com/banking/service/BankingService.java) calls `saveAndFlush()`. This guarantees Hibernate issues an `INSERT` rather than `merge()`/`UPDATE`, allowing PostgreSQL's primary key constraint on `bank_transaction(transaction_id)` to reject the losing thread and roll back its balance update.

---

## 3. Transaction Boundaries & Connection Pool Design

- **Thread Pool** ([ThreadPoolConfig](src/main/java/com/banking/config/ThreadPoolConfig.java)): Bounded `ArrayBlockingQueue(5000)` with `CallerRunsPolicy` backpressure prevents unbounded memory growth under traffic spikes.
- **Connection Pool** ([application.yml](src/main/resources/application.yml)): HikariCP `maximum-pool-size: 20`.
- **Avoiding Pool Deadlock & FK Visibility Errors**: [BankingService.processTransaction](src/main/java/com/banking/service/BankingService.java) uses `TransactionTemplate` instead of holding an outer `@Transactional` across `REQUIRES_NEW` calls:
  - Success audits ([AuditService.recordAudit](src/main/java/com/banking/service/AuditService.java)) run inside the active transaction (`Propagation.REQUIRED`), so `transaction_audit_transaction_id_fkey` sees the uncommitted `bank_transaction` row and only **1** pool connection is held per thread.
  - Failure audits (`AuditService.recordFailure`) run in `Propagation.REQUIRES_NEW` *after* `TransactionTemplate` rolls back and releases its connection, preventing 2-connections-per-thread pool starvation at 20 threads.

---

## 4. Performance Analysis (50,000-Transaction Benchmark)

| Threads | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | `p95(ms)` |
| :---: | :---: | :---: | :---: |
| 1 | 1,547,184 ms | 32.32 | 42 ms |
| 5 | 473,102 ms | 105.69 | 76 ms |
| 10 | 422,837 ms | 118.25 | 144 ms |
| 20 | 356,895 ms | 140.10 | 229 ms |

- **1 → 5 threads (3.27× speedup)**: Transactions are I/O-bound; 5 threads overlap PostgreSQL round-trip and commit waits.
- **5 → 20 threads (diminishing gains, rising `p95`)**: Bounded by **Amdahl's Law**, **row-level lock contention** on the 200 accounts (50% transfers lock 2 rows), **HikariCP pool saturation** (20 connections), Docker virtual disk WAL `fsync`, and synchronous file/console logging.

For full `EXPLAIN ANALYZE` query plans (including the Query 5 `OR` → `UNION ALL` optimization from **96.932 ms → 12.929 ms**), see [phase5_performance_analysis.md](phase5_performance_analysis.md).

---

## 5. Production Trade-Offs

- **Multi-Node Scaling**: Pessimistic DB locks work cleanly for a single primary database; multi-region/sharded deployments would require partitioned account shards or distributed coordination (e.g., Saga pattern).
- **Async Audit / Logging**: Moving `transaction_audit` and operational logs to an asynchronous outbox or message broker (Kafka) would remove audit/disk I/O from the critical transaction path and increase TPS.
- **Read/Write Separation**: Routing analytical queries ([analytical_queries.sql](src/main/resources/analytical_queries.sql)) to a PostgreSQL read replica prevents heavy aggregations from competing with OLTP row locks.
