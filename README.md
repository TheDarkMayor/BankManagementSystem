# Bank Management & High-Concurrency Transaction System

A thread-safe, ACID-compliant banking transaction engine built with **Java 17**, **Spring Boot 3.3.5**, **Spring Data JPA**, and **PostgreSQL 16**. It processes concurrent deposits, withdrawals, and transfers with pessimistic row-level locking (`SELECT ... FOR UPDATE`), deadlock-free ordered lock acquisition, two-tier idempotency, separated operational/audit logging, and a 50,000-transaction load simulator.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| Language | Java 17 |
| Framework | Spring Boot 3.3.5 (Web, Data JPA, Validation) |
| Database | PostgreSQL 16 (`postgres:16-alpine`), HikariCP |
| Test Database | H2 in-memory (`BaseIntegrationTest`) |
| Logging | SLF4J + Logback with MDC (`txId`, `txType`) |
| Testing | JUnit 5, AssertJ, Spring Boot Test |
| Infrastructure | Docker Compose, Maven |

---

## Prerequisites

- **Java 17+**
- **Maven 3.9+**
- **Docker Desktop** (for PostgreSQL) or a local PostgreSQL 16+ instance

---

## Quick Start

```powershell
# 1. Start PostgreSQL (exposed on localhost:5433)
docker compose up -d

# 2. Build and run all integration & concurrency tests (uses H2 in-memory DB)
mvn clean test

# 3. Run the mandatory concurrency test specifically
mvn test -Dtest=ConcurrentWithdrawalTest

# 4. Run the REST API server (http://localhost:8081)
mvn spring-boot:run

# 5. Run the 50,000-transaction benchmark suite (1, 5, 10, 20 threads) against PostgreSQL
mvn spring-boot:run "-Dspring-boot.run.profiles=benchmark"
```

### API Endpoint

`POST /api/transactions`

```json
{
  "transactionId": "550e8400-e29b-41d4-a716-446655440000",
  "type": "TRANSFER",
  "sourceAccountId": "ACC-00001",
  "destinationAccountId": "ACC-00002",
  "amount": 1500.00,
  "channel": "API"
}
```

---

## Architecture

```mermaid
flowchart LR
    Client["Client / Load Simulator"] --> Controller["TransactionController"]
    Controller --> Service["BankingService (TransactionTemplate)"]
    Service --> Repo["AccountRepository (SELECT ... FOR UPDATE)"]
    Service --> Ledger["BankTransactionRepository (Persistable + PK)"]
    Service --> Audit["AuditService (REQUIRED / REQUIRES_NEW)"]
    Repo --> DB[("PostgreSQL 16")]
    Ledger --> DB
    Audit --> DB
```

---

## Entity-Relationship Diagram

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : owns
    ACCOUNT ||--o{ BANK_TRANSACTION : "source / destination"
    BANK_TRANSACTION ||--o{ TRANSACTION_AUDIT : "logged in"
    BANK_TRANSACTION ||--o{ FAILED_TRANSACTION : "details in"

    CUSTOMER {
        bigint customer_id PK
        varchar national_id UK
        varchar full_name
    }
    ACCOUNT {
        varchar account_id PK
        bigint customer_id FK
        decimal balance
        varchar currency
        varchar status
        bigint version
    }
    BANK_TRANSACTION {
        varchar transaction_id PK
        varchar type
        varchar source_account_id FK
        varchar destination_account_id FK
        decimal amount
        varchar status
        varchar channel
    }
    TRANSACTION_AUDIT {
        bigint audit_id PK
        varchar transaction_id FK
        varchar thread_name
        bigint duration_ms
        varchar execution_status
    }
    FAILED_TRANSACTION {
        bigint failure_id PK
        varchar transaction_id FK
        varchar error_category
        text failure_reason
    }
```

---

## Key Design Decisions

- **Concurrency & Deadlock Prevention**: Transfers acquire pessimistic write locks (`SELECT ... FOR UPDATE`) in canonical lexicographical order (`min(src, dest)` then `max(src, dest)`), eliminating AB-BA deadlocks.
- **Two-Tier Idempotency**: Tier 1 checks `existsByTransactionId(txId)` at the service layer; Tier 2 implements `Persistable<String>` on `BankTransaction` and calls `saveAndFlush()`, forcing an `INSERT` so the database primary key rejects concurrent duplicates.
- **Separated Operational Logs & Business Audit**: Logback writes operational traces with MDC (`txId`, `txType`) to console and `logs/banking.log`. Business audit rows are persisted to `transaction_audit` (same transaction on success) and `failed_transaction` (`Propagation.REQUIRES_NEW` after rollback on failure).

---

## 50,000-Transaction Benchmark Results (PostgreSQL 16)

Workload: 50,000 pre-generated transactions per run (50% `TRANSFER`, 30% `WITHDRAWAL`, 20% `DEPOSIT`, ~2% duplicate IDs, ~2% invalid accounts) across 200 active accounts.

| Threads | Total | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | `p95(ms)` |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **1** | 50,000 | 48,086 | 1,914 | 1,547,184 ms | 32.32 | 42 ms |
| **5** | 50,000 | 48,086 | 1,914 | 473,102 ms | 105.69 | 76 ms |
| **10** | 50,000 | 48,086 | 1,914 | 422,837 ms | 118.25 | 144 ms |
| **20** | 50,000 | 48,086 | 1,914 | 356,895 ms | 140.10 | 229 ms |

---

## Viewing `EXPLAIN ANALYZE` Results

After running the `benchmark` profile, execute the 5 analytical queries against PostgreSQL:

```powershell
Get-Content src\main\resources\analytical_queries.sql | docker exec -i banking-postgres psql -U banking_app -d banking_db
```

Full benchmark analysis and before/after `EXPLAIN ANALYZE` query plans are documented in [phase5_performance_analysis.md](phase5_performance_analysis.md) and [DESIGN.md](DESIGN.md).
