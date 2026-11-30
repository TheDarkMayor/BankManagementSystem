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
