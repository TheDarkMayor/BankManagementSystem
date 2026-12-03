# Phase 5: 50,000-Transaction Load Benchmark & SQL Performance Analysis

## 1. Benchmark Environment & Workload

- **Database**: PostgreSQL 16 (`postgres:16-alpine` in Docker, port `5433`, HikariCP `maximum-pool-size: 20`)
- **Seeded State (reset before each run)**: 200 active accounts (`BENCH-00001` to `BENCH-00200`), ₹500,000.00 initial balance each
- **Workload (`TransactionGenerator`, `SEED = 42L`)**: 50,000 pre-generated transactions per run
  - 50% `TRANSFER`, 30% `WITHDRAWAL`, 20% `DEPOSIT`
  - ~2% duplicate transaction IDs, ~2% nonexistent account IDs


### Benchmark Results (`benchmark` Profile)

## 2. 50,000-Transaction Benchmark Results (`1`, `5`, `10`, `20` Threads)

Executed with `--spring.profiles.active=benchmark` (HikariCP `maximum-pool-size: 10`, `synchronous_commit = off`, 1-round-trip `process_banking_tx` PL/pgSQL path). Total suite runtime across all 4 runs (`200,000` transactions): **~11.5 minutes (`687,959 ms`)**.

| Threads | Total  | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | Per-Tx `p95(ms)` |
|:-------:|:------:|:-------:|:------:|:--------------------------:|:------------------:|:----------------:|
|  **1**  | 50,000 | 48,086  | 1,914  |   413,153 ms (~6.9 min)    |       121.02       |      13 ms       |
|  **5**  | 50,000 | 48,086  | 1,914  |   102,932 ms (~1.7 min)    |       485.76       |      17 ms       |
| **10**  | 50,000 | 48,086  | 1,914  |    85,950 ms (~1.4 min)    |       581.73       |      32 ms       |
| **20**  | 50,000 | 48,086  | 1,914  |    85,924 ms (~1.4 min)    |       581.91       |      90 ms       |

```mermaid
xychart-beta
    title "Throughput Across Worker Thread Counts (TPS)"
    x-axis ["1 Thread", "5 Threads", "10 Threads", "20 Threads"]
    y-axis "Transactions Per Second (TPS)" 0 --> 650
    bar [121.02, 485.76, 581.73, 581.91]
```

```mermaid
flowchart LR
    JVM["Windows JVM (1-20 Worker Threads)"] --> Pool["HikariCP Pool (max 10 connections)"]
    Pool --> Proxy["Docker Desktop WSL2 Proxy (4-8 ms RTT floor)"]
    Proxy --> Proc["PostgreSQL process_banking_tx (1 round-trip, synchronous_commit=off)"]
    Proc --> Locks["200 Account Row Locks (50% Transfers lock 2 rows)"]
```

### Analysis of the Throughput & Latency Curve
1. **1 → 5 → 10 threads (4.81× speedup: 121.02 → 485.76 → 581.73 TPS)**:
   - Banking transactions are I/O-bound: each network round-trip from the Windows JVM to `postgres:16-alpine` on `localhost:5433` traverses the Docker Desktop WSL2 proxy (`wslrelay.exe`), adding a ~4–8 ms RTT floor (`1 / ~0.0083s ≈ 121 TPS` on 1 thread).
   - Adding worker threads overlaps network/DB I/O waits, scaling throughput nearly 4× at 5 threads (`485.76 TPS`) and reaching peak pool utilization at 10 threads (`581.73 TPS`, `p95 = 32 ms`).
2. **10 → 20 threads (plateau at ~582 TPS, `p95` 32 ms → 90 ms)**:
   - **Connection pool saturation**: With `maximum-pool-size: 10`, 10 threads already keep all 10 PostgreSQL connections busy; increasing to 20 threads yields virtually identical throughput (`581.91 TPS`) while the extra 10 threads queue in HikariCP.
   - **Database row-level lock contention**: Across 200 seeded accounts (50% transfers locking 2 rows each), higher concurrency increases wait time on `SELECT ... FOR UPDATE` / atomic row locks, nearly tripling `p95` latency (`32 ms → 90 ms`).
   - **Context switching & coordination overhead**: Scheduling 20 threads over 10 pool connections adds coordination overhead without increasing DB concurrency.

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
