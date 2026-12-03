# System Design Document

## 1. Concurrency Strategy & Deadlock Prevention

### Locking Mechanism Used: Pessimistic Write (Exclusive Row-Level) Locking
Under high contention on shared accounts (e.g., concurrent withdrawals or transfers), pure optimistic locking (`@Version`) triggers frequent `OptimisticLockException` retries and wasted work. Instead, the system uses **database-level pessimistic exclusive row locks** (complemented by `version` tracking on `Account` and a database `CHECK (balance >= 0)` constraint):

- **Transfers**: Acquire exclusive row locks in canonical lexicographical order (`COLLATE "C"` / `String.compareTo`) via `SELECT ... FOR UPDATE` (in [`BankingService`](src/main/java/com/banking/service/BankingService.java) — `process_banking_tx` on PostgreSQL and `SQL_LOCK_PAIR` on H2, as well as [`AccountRepository.findByIdForUpdate`](src/main/java/com/banking/repository/AccountRepository.java) with `LockModeType.PESSIMISTIC_WRITE`).
- **Deposits & Withdrawals**: Execute a single atomic `UPDATE account SET balance = balance ± ?, version = version + 1 ... WHERE account_id = ? AND status = 'ACTIVE' [AND balance >= ?]`, which acquires PostgreSQL's exclusive row lock directly on the target row for the duration of the transaction.

### Why Project Design Choices Prevent Lost Updates, Dirty Outcomes, Negative Balances, and Avoidable Deadlocks

1. **Prevents Lost Updates**:
   - A lost update occurs when two concurrent threads read the same balance `B`, compute `B - X` and `B - Y` independently, and the second write overwrites the first.
   - Because `SELECT ... FOR UPDATE` and atomic `UPDATE`s acquire an **exclusive row lock** on the `account` row, Thread 2 blocks until Thread 1 commits or rolls back. Thread 2 only reads/modifies the row *after* Thread 1's committed balance is visible, so both deltas are applied sequentially (`B - X - Y`).
   - Additionally, using exact decimal types (`BigDecimal` in Java, `DECIMAL(15,2)` / `NUMERIC(15,2)` in PostgreSQL) avoids floating-point rounding drift across high-volume runs.

2. **Prevents Dirty Outcomes (Dirty Reads, Partial Mutations & Duplicate Charges)**:
   - Under PostgreSQL's `READ COMMITTED` isolation and explicit ACID transaction boundaries (single-statement implicit transaction in `process_banking_tx` or `TransactionTemplate` on H2), uncommitted balance changes are invisible to all other transactions.
   - If any validation fails (`InsufficientBalanceException`, `AccountInactiveException`, `AccountNotFoundException`, `InvalidTransactionException`) or a duplicate `transaction_id` violates the `bank_transaction` primary key, the entire transaction rolls back automatically—leaving no partial debit/credit or orphan ledger/audit row.
   - **Idempotency enforcement**: `bank_transaction(transaction_id)` acts as an immutable primary-key guard so retried or concurrent duplicate submissions never double-apply a balance mutation.

3. **Prevents Negative Balances (Defense in Depth)**:
   - **Serialized check-then-debit**: Exclusive row locks prevent two concurrent withdrawals/transfers from both passing the `balance >= amount` check against the same pre-debit balance.
   - **Atomic predicate & DB constraint**: `WITHDRAWAL` enforces `AND balance >= ?` inside the `UPDATE` statement itself, `TRANSFER` validates `source.balance >= amount` while holding the `FOR UPDATE` lock, and [`schema.sql`](src/main/resources/schema.sql) enforces `CONSTRAINT chk_balance_non_negative CHECK (balance >= 0)` as a hard database-level invariant.

4. **Prevents Avoidable Deadlocks (Row-Level & Connection-Pool)**:
   - **Canonical row-lock ordering**: Opposite-direction transfers (`A → B` and `B → A`) would deadlock if each thread locked its source account first. Both `process_banking_tx` (`COLLATE "C"`) and `processTransfer` (`String.compareTo`) always lock the lexicographically lower `account_id` before the higher `account_id`, eliminating circular lock-wait cycles (`A → B → A`). Self-transfers (`srcId.equals(destId)`) are also rejected before acquiring locks.
   - **No connection-pool deadlocks**: Success ledger/audit writes run inside the same single connection/transaction as the balance update, while [`AuditService.recordFailure`](src/main/java/com/banking/service/AuditService.java) (`Propagation.REQUIRES_NEW`) runs *only after* the main transaction has rolled back and released its HikariCP connection—preventing 2-connections-per-thread pool starvation under concurrency.
   - **Bounded thread-pool backpressure**: [`ThreadPoolConfig`](src/main/java/com/banking/config/ThreadPoolConfig.java) uses a bounded `ArrayBlockingQueue(5000)` with `CallerRunsPolicy`, preventing unbounded thread/queue growth under traffic spikes.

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

## 2. Idempotency Enforcement

- **Database Primary Key (`bank_transaction.transaction_id`)**: Both the PostgreSQL PL/pgSQL path (`process_banking_tx`) and the H2 `JdbcTemplate` path insert directly into `bank_transaction` using the client-supplied `transaction_id` as the primary key. Concurrent or repeated submissions trigger a unique/PK violation (`SQLState 23505`), automatically rolling back any balance mutation.
- **Application Mapping**: [`BankingService`](src/main/java/com/banking/service/BankingService.java) catches `DataIntegrityViolationException`, maps it to `DuplicateTransactionException` (HTTP `409`), and records the rejected attempt via `AuditService.recordFailure`.

---

## 3. Transaction Boundaries & Connection Pool Design

- **Thread Pool** ([ThreadPoolConfig](src/main/java/com/banking/config/ThreadPoolConfig.java)): Bounded `ArrayBlockingQueue(5000)` with `CallerRunsPolicy` backpressure prevents unbounded memory growth under traffic spikes.
- **Connection Pool**: HikariCP `maximum-pool-size: 30` in [application.yml](src/main/resources/application.yml) for general API traffic, and `maximum-pool-size: 10` in [application-benchmark.yml](src/main/resources/application-benchmark.yml) during benchmarks.
- **Avoiding Pool Deadlock & FK Visibility Errors**:
  - Success ledger and audit writes execute inside the same single transaction/connection as the balance update (`process_banking_tx` on PostgreSQL; `TransactionTemplate` on H2), so `transaction_audit_transaction_id_fkey` sees the `bank_transaction` row and only **1** pool connection is held per thread.
  - Failure audits ([AuditService.recordFailure](src/main/java/com/banking/service/AuditService.java)) run in `Propagation.REQUIRES_NEW` *only after* the main transaction has rolled back and released its connection, preventing 2-connections-per-thread pool starvation.

```mermaid
flowchart TD
    Req["Incoming TransactionRequest"] --> Val["1. validateRequest (No DB connection)"]
    Val --> Exec["2. Execute Main Txn (1 HikariCP connection)"]
    Exec -->|Success| Commit["Commit Balance + Ledger + Audit -> Release Connection"]
    Exec -->|BankingException / PK 23505| Rollback["Rollback Main Txn & Release Connection"]
    Rollback --> FailAudit["3. AuditService.recordFailure (REQUIRES_NEW, 1 connection)"]
    FailAudit --> Err["Return HTTP 4xx / Throw BankingException"]
```

---

## 4. Performance Analysis (50,000-Transaction Benchmark)

| Threads | Total | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | `p95(ms)` |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| 1 | 50,000 | 48,086 | 1,914 | 413,153 ms (~6.9 min) | 121.02 | 13 ms |
| 5 | 50,000 | 48,086 | 1,914 | 102,932 ms (~1.7 min) | 485.76 | 17 ms |
| 10 | 50,000 | 48,086 | 1,914 | 85,950 ms (~1.4 min) | 581.73 | 32 ms |
| 20 | 50,000 | 48,086 | 1,914 | 85,924 ms (~1.4 min) | 581.91 | 90 ms |

- **1 → 5 → 10 threads (4.81× speedup)**: Concurrent threads overlap Windows↔Docker WSL2 network I/O waits.
- **10 → 20 threads (plateau at ~582 TPS)**: With `maximum-pool-size: 10`, 10 threads fully saturate the 10-connection pool (`581.73 TPS`); 20 threads produce identical throughput (`581.91 TPS`) while `p95` rises nearly 3× (`32 ms → 90 ms`) due to pool queueing and row-lock contention across 200 accounts.

For full `EXPLAIN ANALYZE` query plans (including the Query 5 `OR` → `UNION ALL` optimization from **96.932 ms → 12.929 ms**) and detailed before/after benchmark breakdowns, see [performance_analysis.md](performance_analysis.md).

---

## 5. Production Trade-Offs

- **Multi-Node Scaling**: Pessimistic DB locks work cleanly for a single primary database; multi-region/sharded deployments would require partitioned account shards or distributed coordination (e.g., Saga pattern).
- **Async Audit / Logging**: Moving `transaction_audit` and operational logs to an asynchronous outbox or message broker (Kafka) would remove audit/disk I/O from the critical transaction path and increase TPS.
- **Read/Write Separation**: Routing analytical queries ([analytical_queries.sql](src/main/resources/analytical_queries.sql)) to a PostgreSQL read replica prevents heavy aggregations from competing with OLTP row locks.
