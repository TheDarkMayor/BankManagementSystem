# Phase 5: 50,000-Transaction Load Benchmark & SQL Performance Analysis

## 1. Benchmark Environment & Workload

- **Database**: PostgreSQL 16 (`postgres:16-alpine` in Docker, port `5433`, HikariCP `maximum-pool-size: 20`)
- **Seeded State (reset before each run)**: 200 active accounts (`BENCH-00001` to `BENCH-00200`), ₹500,000.00 initial balance each
- **Workload (`TransactionGenerator`, `SEED = 42L`)**: 50,000 pre-generated transactions per run
  - 50% `TRANSFER`, 30% `WITHDRAWAL`, 20% `DEPOSIT`
  - ~2% duplicate transaction IDs, ~2% nonexistent account IDs

---

## 2. 50,000-Transaction Benchmark Results (`1`, `5`, `10`, `20` Threads)

| Threads | Total | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | Per-Tx `p95(ms)` |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **1** | 50,000 | 48,086 | 1,914 | 1,547,184 ms (~25.8 min) | 32.32 | 42 ms |
| **5** | 50,000 | 48,086 | 1,914 | 473,102 ms (~7.9 min) | 105.69 | 76 ms |
| **10** | 50,000 | 48,086 | 1,914 | 422,837 ms (~7.0 min) | 118.25 | 144 ms |
| **20** | 50,000 | 48,086 | 1,914 | 356,895 ms (~5.9 min) | 140.10 | 229 ms |

### Analysis of the Throughput & Latency Curve

1. **1 → 5 threads (3.27× speedup: 32.32 → 105.69 TPS)**
   - Banking transactions are I/O-bound (multiple DB round trips per transaction: idempotency check, `SELECT ... FOR UPDATE`, `UPDATE account`, `INSERT bank_transaction`, `INSERT transaction_audit`, `COMMIT`).
   - With 1 thread, CPU sits idle waiting for PostgreSQL network/disk I/O. With 5 threads, concurrent threads overlap I/O waits, cutting total elapsed time from 25.8 minutes to 7.9 minutes.

2. **5 → 10 → 20 threads (diminishing returns: 105.69 → 118.25 → 140.10 TPS)**
   - **Row-level lock contention (`SELECT ... FOR UPDATE`)**: With 200 accounts and 20 concurrent threads (where 50% of transactions are transfers locking 2 accounts each), multiple threads frequently contend for the same account row locks.
   - **HikariCP & PostgreSQL WAL/fsync saturation**: `application.yml` configures `maximum-pool-size: 20`. At 20 threads, every pool connection is occupied and PostgreSQL's WAL fsync/commit path on Docker virtual disk becomes a shared bottleneck.
   - **Amdahl's Law & synchronous logging**: Synchronous console + rolling file logging (`logs/banking.log`) and shared serial sections bound maximum speedup.

3. **Why total `Elapsed(ms)` decreases while per-transaction `p95(ms)` increases (42 ms → 229 ms)**
   - Total batch time measures **system throughput** (parallelism reduces wall-clock time from 1,547 s to 357 s).
   - `p95` measures **individual transaction latency**, which rises under higher concurrency because individual transactions spend more time waiting in row-lock queues, HikariCP/DB CPU queues, and disk commit queues.

---

### Post-Optimization Benchmark Results (`benchmark` Profile)

After optimizing the transaction execution path and benchmark configuration (`--spring.profiles.active=benchmark`, HikariCP `maximum-pool-size: 10`), the full 4-run suite (`200,000` total transactions) dropped from **~46.7 minutes (`2,800,018 ms`)** to **~13.0 minutes (`780,177 ms`)** (**3.59× overall speedup**):

| Threads | Total  | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) |          Per-Tx `p95(ms)`           |       Speedup vs Baseline       |
|:-------:|:------:|:-------:|:------:|:--------------------------:|:------------------:|:-----------------------------------:|:-------------------------------:|
|  **1**  | 50,000 | 48,086  | 1,914  |   388,907 ms (~6.5 min)    |       128.57       |                11 ms                | **3.98×** (32.32 → 128.57 TPS)  |
|  **5**  | 50,000 | 48,086  | 1,914  |   129,891 ms (~2.2 min)    |       384.94       |                24 ms                | **3.64×** (105.69 → 384.94 TPS) |
| **10**  | 50,000 | 48,086  | 1,914  |   145,569 ms (~2.4 min)    |       343.48       |                60 ms                | **2.90×** (118.25 → 343.48 TPS) |
| **20**  | 50,000 | 48,086  | 1,914  |   115,810 ms (~1.9 min)    |       431.74       | 127 ms (`avg=46.30ms`, `p99=233ms`) | **3.08×** (140.10 → 431.74 TPS) |

```mermaid
xychart-beta
    title "Throughput Comparison: Baseline vs Optimized (TPS)"
    x-axis ["1 Thread", "5 Threads", "10 Threads", "20 Threads"]
    y-axis "Transactions Per Second (TPS)" 0 --> 500
    bar [32.32, 105.69, 118.25, 140.10]
    bar [128.57, 384.94, 343.48, 431.74]
```

```mermaid
flowchart LR
    JVM["Windows JVM (1-20 Worker Threads)"] --> Pool["HikariCP Pool (max 10 connections)"]
    Pool --> Proxy["Docker Desktop WSL2 Proxy (4-8 ms RTT floor)"]
    Proxy --> Proc["PostgreSQL process_banking_tx (1 round-trip, synchronous_commit=off)"]
    Proc --> Locks["200 Account Row Locks (50% Transfers lock 2 rows)"]
```

#### What Was Changed
1. **Single-round-trip PostgreSQL PL/pgSQL execution (`BankingService.processTransaction` → `process_banking_tx`)**:
   - Replaced 6–8 sequential JPA/Hibernate round-trips per transaction (`existsByTransactionId`, `SELECT ... FOR UPDATE`, `UPDATE account`, `saveAndFlush`, `GenerationType.IDENTITY` audit insert, `COMMIT`) with a single autocommit PL/pgSQL function `process_banking_tx(...)` executing canonical `COLLATE "C"` ordered row locks, balance updates, `bank_transaction` insert (relying on the PK for idempotency), and `transaction_audit` insert in 1 DB round-trip.
   - Moved request validation and logging outside the DB transaction and wrapped Logback appenders in `AsyncAppender` (`neverBlock=true`).
2. **Eliminated FK failure storms (`AuditService.recordFailure`)**:
   - Switched failure recording to `JdbcTemplate` (`ON CONFLICT (transaction_id) DO NOTHING`) and skipped the doomed `bank_transaction` insert on PostgreSQL for `AccountNotFoundException` (`INVALID-ACC-*`), preventing ~1,000 `REQUIRES_NEW` rollbacks and `BatchUpdateException` stack traces per 50k run.
3. **Batch seeding (`BenchmarkRunner.resetAndSeedDatabase`)**:
   - Replaced ~600 sequential JPA queries per run with `TRUNCATE ... RESTART IDENTITY CASCADE` and `JdbcTemplate.batchUpdate(...)`, cutting setup time from ~15.4s to milliseconds.
4. **Benchmark DB & pool tuning (`application-benchmark.yml`)**:
   - Configured `connection-init-sql: SET synchronous_commit = off`, `maximum-pool-size: 10`, `minimum-idle: 10`, `prepareThreshold: 1`, `reWriteBatchedInserts: true`, and `sslMode: disable`.

#### Reason Behind the Results
1. **Why 1-thread throughput jumped ~4× (32.32 → 128.57 TPS, `p95` 42 ms → 11 ms)**:
   - Collapsing 6–8 sequential SQL round-trips + `fsync` commits into 1 autocommit round-trip with `synchronous_commit = off` cut per-transaction latency to ~7.8 ms on average.
2. **Why throughput plateaus around ~343–432 TPS instead of ~2,500–5,500 TPS**:
   - **Docker Desktop (WSL2) TCP port-forwarding latency**: Each network round-trip from the Windows JVM to `postgres:16-alpine` on `localhost:5433` traverses the Windows↔WSL2 proxy (`wslrelay.exe`), adding a ~4–8 ms RTT floor per query (`1 / ~0.0078s ≈ 128 TPS` on 1 thread).
   - **Pool saturation & row-lock contention (`5` → `10` → `20` threads)**: With `maximum-pool-size: 10` and 200 seeded accounts (50% transfers locking 2 accounts each), concurrency above 5 threads saturates the 10-connection pool and increases row-lock queueing (`p95` rises from 11 ms → 24 ms → 60 ms → 127 ms), while 20 threads still slightly edge out 10 threads in total wall-clock time by keeping the pool queue continuously fed across occasional `REQUIRES_NEW` failure-recording pauses and lock waits.
   - To reach ~2,500+ TPS on 1 thread, the benchmark would need to target a native local PostgreSQL instance (sub-0.2 ms loopback RTT) or run inside WSL2/the Docker network to bypass Windows↔WSL2 port forwarding.
3. - Scaling from 1 to 5 workers yielded a near-linear 3x improvement in throughput (128 TPS to 384 TPS), indicating efficient utilization of CPU cores and database connections. However, scaling to 20 workers resulted in diminishing returns (431 TPS), accompanied by an increase in p95 latency (from 24ms to 127ms).
4. - Identified Bottlenecks at High Concurrency:
5. - Database Row-Level Lock Contention: As thread count increases, the probability of concurrent transfers targeting the same ACCOUNT rows increases. Threads must wait for SELECT ... FOR UPDATE (or atomic update) locks to release, increasing p95 latency.
6. - Connection Pool Saturation: With a HikariCP maximum-pool-size of 30, 20 active worker threads leave minimal headroom. Occasional thread blocking occurs while waiting for a connection to be returned to the pool.
7. - Context Switching Overhead: Beyond the optimal thread count (aligned with available CPU cores), the OS spends more time switching between threads than executing actual business logic.
---

## 3. SQL Query Optimization & `EXPLAIN ANALYZE` (on 48,086 `bank_transaction` rows)

### Summary of Findings

| Query | Plan Without Custom Indexes | Plan With Custom Indexes | Key Observation |
| :--- | :--- | :--- | :--- |
| **Q1: Top 10 Accounts by Volume** | `Seq Scan` on `bank_transaction` (213.080 ms) | `Seq Scan` on `bank_transaction` | Reads 100% of `SUCCESS` rows across the 48k-row table; PostgreSQL's planner rightly chooses `Seq Scan` over `Index Scan` when selectivity is ~100%. |
| **Q2: Failed Txns by Reason** | `Seq Scan` on `failed_transaction` (3.904 ms) | `Seq Scan` on `failed_transaction` (19.168 ms cold) | Only 955 rows in `failed_transaction`; full scan fits in a few pages. `idx_failed_category` helps when table grows to millions of rows with selective `WHERE` filters. |
| **Q3: Daily Volume by Type** | `Seq Scan` on `bank_transaction` (96.853 ms) | `Seq Scan` on `bank_transaction` (146.505 ms) | Partial index `idx_txn_success_type` is skipped because 100% of rows in `bank_transaction` have `status = 'SUCCESS'`. |
| **Q4: Accounts > 10 Txns** | `Seq Scan` on `bank_transaction` (107.922 ms) | `Seq Scan` on `bank_transaction` (103.652 ms) | Aggregates all 48,086 rows; `Hash Join` + `HashAggregate` is optimal for full-table aggregation. |
| **Q5: Customer History (`OR` vs `UNION ALL`)** | `Seq Scan` on `account` + `Seq Scan` on `bank_transaction` (96.932 ms with `OR`) | **`Index Scan` (`idx_account_customer`) + `Bitmap Index Scan` (`idx_txn_source_account` & `idx_txn_dest_account`)** (**12.929 ms**) | Rewriting `WHERE src IN (...) OR dest IN (...)` to `UNION ALL` unlocked both transaction indexes, cutting execution time from **96.932 ms → 12.929 ms (7.5× faster)** and scanning only 338 heap blocks instead of all 48,086 rows. |

---

### Query 5 `EXPLAIN ANALYZE`: `OR` (Seq Scan) vs `UNION ALL` (Index Scans)

**Before (`OR` filter — forced `Seq Scan` on `bank_transaction`, 96.932 ms):**
```text
Sort  (cost=6428.76..6513.54 rows=33914 width=133) (actual time=95.973..96.033 rows=392 loops=1)
  CTE customer_accounts
    ->  Index Scan using idx_account_customer on account  (actual time=0.249..0.252 rows=1 loops=1)
          Index Cond: (customer_id = 1501)
  ->  Seq Scan on bank_transaction bt  (actual time=1.204..94.088 rows=392 loops=1)
        Filter: ((hashed SubPlan 3) OR (hashed SubPlan 4))
        Rows Removed by Filter: 47694
Execution Time: 96.932 ms
```

**After (`UNION ALL` — uses `idx_txn_source_account` + `idx_txn_dest_account`, 12.929 ms):**
```text
Sort  (cost=898.84..899.74 rows=360 width=133) (actual time=11.266..11.333 rows=392 loops=1)
  CTE customer_accounts
    ->  Index Scan using idx_account_customer on account  (actual time=0.645..0.649 rows=1 loops=1)
          Index Cond: (customer_id = 1501)
  ->  Append  (actual time=2.076..10.216 rows=392 loops=1)
        ->  Nested Loop  (actual time=2.074..7.335 rows=228 loops=1)
              ->  Bitmap Heap Scan on bank_transaction bt  (actual time=1.255..6.312 rows=228 loops=1)
                    Heap Blocks: exact=194
                    ->  Bitmap Index Scan on idx_txn_source_account  (actual time=1.143..1.143 rows=228 loops=1)
        ->  Nested Loop  (actual time=1.454..2.692 rows=164 loops=1)
              ->  Bitmap Heap Scan on bank_transaction bt_1  (actual time=1.405..2.545 rows=164 loops=1)
                    Heap Blocks: exact=144
                    ->  Bitmap Index Scan on idx_txn_dest_account  (actual time=1.342..1.342 rows=164 loops=1)
Execution Time: 12.929 ms
```
