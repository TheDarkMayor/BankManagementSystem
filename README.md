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

# 4. Run the REST API server & Web UI (http://localhost:8081)
mvn spring-boot:run

# 5. Run the 50,000-transaction benchmark suite (1, 5, 10, 20 threads) against PostgreSQL
mvn spring-boot:run "-Dspring-boot.run.profiles=benchmark"
```

### Web UI & API Authentication

Open `http://localhost:8081` in your browser (or authenticate against `POST /api/auth/login` for API calls) using the default demo credentials:

| Role | Username | Password | Access |
| :--- | :--- | :--- | :--- |
| **ADMIN** | `admin` | `admin123` | Full dashboard, all accounts, ledger/failures, execute any transaction |
| **CUSTOMER** | `<customer_id>` (e.g., `1`) | `customer123` | Own accounts only, execute transactions on owned accounts |

Include the returned token as `Authorization: Bearer <token>` on `/api/**` requests:

```powershell
# Login and call POST /api/transactions
$login = Invoke-RestMethod -Method Post -Uri http://localhost:8081/api/auth/login -ContentType "application/json" -Body '{"username":"admin","password":"admin123"}'
```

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

![Bank Management System — Project Directory & Codebase Structure](docs/images/project-structure.jpg)

```mermaid
flowchart LR
    Client["React UI / REST Client / Load Simulator"] --> Auth["AuthInterceptor (HMAC Token)"]
    Auth --> Controller["TransactionController"]
    Controller --> Service["BankingService (PL/pgSQL / JdbcTemplate)"]
    Service --> DB[("PostgreSQL 16")]
    Service -->|On Failure| Audit["AuditService (REQUIRES_NEW)"]
    Audit --> DB
```

---

## Entity-Relationship Diagram

```mermaid
erDiagram
    direction LR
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

- **Concurrency & Deadlock Prevention**: Transfers acquire pessimistic write locks (`SELECT ... FOR UPDATE`) in canonical lexicographical order (`COLLATE "C"` / `min(src, dest)` then `max(src, dest)`), eliminating AB-BA deadlocks. Deposits and withdrawals use atomic `UPDATE`s with `WHERE status = 'ACTIVE'` and `WHERE balance >= amount`.
- **Single-Round-Trip PostgreSQL Path & Idempotency**: On PostgreSQL, `BankingService` executes `process_banking_tx(...)` in one autocommit round-trip (locking, balance update, `bank_transaction` insert, and `transaction_audit` insert), relying on `bank_transaction(transaction_id)` PK to reject concurrent or sequential duplicates (`DuplicateTransactionException` / HTTP `409`). H2 integration tests use an equivalent `JdbcTemplate` + `TransactionTemplate` path.
- **Separated Operational Logs & Business Audit**: Logback writes async (`AsyncAppender`), masked operational traces with MDC (`txId`, `txType`) to console and `logs/banking.log`. Business audit rows are persisted to `transaction_audit` (same transaction on success) and `failed_transaction` (`Propagation.REQUIRES_NEW` after rollback on failure).

---

## 50,000-Transaction Benchmark Results (PostgreSQL 16)

Workload: 50,000 pre-generated transactions per run (50% `TRANSFER`, 30% `WITHDRAWAL`, 20% `DEPOSIT`, ~2% duplicate IDs, ~2% invalid accounts) across 200 active accounts (`--spring.profiles.active=benchmark`, HikariCP `maximum-pool-size: 10`).

| Threads | Total | Success | Failed | Total Time (`Elapsed(ms)`) | Throughput (`TPS`) | `p95(ms)` |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **1** | 50,000 | 48,086 | 1,914 | 413,153 ms (~6.9 min) | 121.02 | 13 ms |
| **5** | 50,000 | 48,086 | 1,914 | 102,932 ms (~1.7 min) | 485.76 | 17 ms |
| **10** | 50,000 | 48,086 | 1,914 | 85,950 ms (~1.4 min) | 581.73 | 32 ms |
| **20** | 50,000 | 48,086 | 1,914 | 85,924 ms (~1.4 min) | 581.91 | 90 ms |

---

## Viewing `EXPLAIN ANALYZE` & Report Queries

After running the `benchmark` profile, execute the 5 analytical `EXPLAIN ANALYZE` queries or individual standalone reports in `src/main/resources/reports/` against PostgreSQL:

```powershell
Get-Content src\main\resources\analytical_queries.sql | docker exec -i banking-postgres psql -U banking_app -d banking_db
```

Full benchmark analysis and before/after `EXPLAIN ANALYZE` query plans are documented in [performance_analysis.md](performance_analysis.md) and [DESIGN.md](DESIGN.md).
