# DATABASE DESIGN
## Multi-Threaded Banking Transaction Processing System

---

## 1. Introduction

In any financial system, the database is not "just storage." It is used to prevent data corruption and maintain data integrity. The database must enforce rules that make it impossible to corrupt financial data even when the application has a defect.

This document explains design/idea behind the project's database management system.

---

## 2. Database Selection & Environment

### 2.1 Why PostgreSQL?

PostgreSQL was chosen as the database for this project because it provides reliable transaction handling, data integrity and concurrency management.
It is also better for complex queries as it provides powerful SQL capabilities, including:
- Common Table Expressions (CTEs)
- Window functions
- Advanced joins and subqueries
They become useful when app logic involves complex data relationship

### 2.2 Docker Environment

We run PostgreSQL inside Docker so that every developer — and the evaluator — gets an identical database without installing anything natively.

```yaml
# docker-compose.yml
version: '3.8'

services:
  postgres:
    image: postgres:16-alpine
    container_name: banking-postgres
    restart: unless-stopped
    environment:
      POSTGRES_DB: banking_db
      POSTGRES_USER: banking_app
      POSTGRES_PASSWORD: banking_secret_2026
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data
      - ./src/main/resources/schema.sql:/docker-entrypoint-initdb.d/01-schema.sql
      - ./src/main/resources/data.sql:/docker-entrypoint-initdb.d/02-seed.sql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U banking_app -d banking_db"]
      interval: 5s
      timeout: 5s
      retries: 5

volumes:
  postgres_data:
    driver: local
```

**What's happening here, line by line**:

- `postgres:16-alpine` — We use the Alpine-based image (smaller footprint, ~80 MB vs ~400 MB for the full image). Version 16 is current stable.
- `restart: unless-stopped` — If Docker restarts or the container crashes, it comes back automatically. You won't lose your database mid-benchmark because of a fluke.
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` — These create the database and user on first launch. The password is not production-grade (this is a local development setup).
- `ports: "5432:5432"` — Maps the container's PostgreSQL port to your machine. Your Spring Boot app connects to `localhost:5432`.
- `volumes: postgres_data:/var/lib/postgresql/data` — Persists database data to a Docker volume. Without this, you'd lose all data every time you stop the container.
- `./src/main/resources/schema.sql:/docker-entrypoint-initdb.d/01-schema.sql` — PostgreSQL's Docker image automatically runs any `.sql` files in `/docker-entrypoint-initdb.d/` on first launch, in alphabetical order. The `01-` and `02-` prefixes guarantee schema runs before seed data.
- `healthcheck` — Docker will mark the container as "healthy" only when PostgreSQL is actually ready to accept connections. This prevents your app from starting before the database is ready.

**Commands you need to know**:
```bash
docker compose up -d        # Start PostgreSQL in background
docker compose down          # Stop and remove containers (data persists in volume)
docker compose down -v       # Stop AND delete the data volume (fresh start)
docker compose logs -f       # Tail the PostgreSQL logs
docker exec -it banking-postgres psql -U banking_app -d banking_db  # Open psql shell
```

---

## 3. Relational Modeling Fundamentals

Before we look at the schema, make sure you understand these principles. They're not academic abstractions — every one has a concrete consequence in this project.

### 3.1 Normalization (3NF)

Our schema is in **Third Normal Form (3NF)**. Here's what that means in plain language:

| Normal Form | Rule                                                                           | What It Prevents                                                                                | Example in Our System                                                                                    |
|:------------|:-------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------|:---------------------------------------------------------------------------------------------------------|
| **1NF**     | Every column holds a single atomic value. No repeating groups.                 | Storing multiple account IDs in one column as a comma-separated string.                         | We use separate `source_account_id` and `destination_account_id` columns, not a single "accounts" field. |
| **2NF**     | Every non-key column depends on the *entire* primary key, not just part of it. | Redundancy in composite-key tables.                                                             | Our tables use single-column primary keys, so 2NF is automatic.                                          |
| **3NF**     | No non-key column depends on another non-key column.                           | Storing `customer_name` on the `account` table (it depends on `customer_id`, not `account_id`). | Customer name lives in `customer`, not `account`. We JOIN when we need it.                               |

**Why we don't go higher (BCNF, 4NF, 5NF)**: Diminishing returns. 3NF eliminates the update anomalies that matter for financial data. Higher normal forms add complexity without meaningful benefit for this workload.

### 3.2 Referential Integrity

Every `FOREIGN KEY` in our schema means: "this value MUST exist in the referenced table." If you try to insert a transaction referencing account `ACC-9999` and that account doesn't exist, the database will reject the INSERT. This is enforced at the database layer, not the application layer.

### 3.3 Why DECIMAL and Not FLOAT

This is non-negotiable in financial software. Here's the proof:

```sql
-- FLOAT/DOUBLE (IEEE 754 binary floating point)
SELECT CAST(0.1 AS DOUBLE PRECISION) + CAST(0.2 AS DOUBLE PRECISION);
-- Result: 0.30000000000000004  ← WRONG

-- DECIMAL (exact decimal arithmetic)
SELECT CAST(0.1 AS DECIMAL(15,2)) + CAST(0.2 AS DECIMAL(15,2));
-- Result: 0.30  ← CORRECT
```

Over 50,000 transactions, floating-point errors accumulate. You'd end up with accounts off by fractions of a rupee, which in banking means your books don't reconcile. Auditors fail you. Regulators fine you.

`DECIMAL(15,2)` means: up to 15 total digits, 2 of which are after the decimal point. This handles amounts up to ₹9,999,999,999,999.99 — sufficient for any assignment scenario.

---

## 4. Entity-Relationship Diagram

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : "owns (1 to N)"
    ACCOUNT ||--o{ BANK_TRANSACTION : "is source of (1 to N)"
    ACCOUNT ||--o{ BANK_TRANSACTION : "is destination of (1 to N)"
    BANK_TRANSACTION ||--o| TRANSACTION_AUDIT : "has audit record (1 to 0..1)"
    BANK_TRANSACTION ||--o| FAILED_TRANSACTION : "has failure record (1 to 0..1)"

    CUSTOMER {
        BIGSERIAL customer_id PK "Auto-generated surrogate key"
        VARCHAR national_id UK "Aadhaar or PAN"
        VARCHAR full_name "NOT NULL"
        VARCHAR email "Optional"
        VARCHAR phone "Optional"
        TIMESTAMP created_at "DEFAULT CURRENT_TIMESTAMP"
    }

    ACCOUNT {
        VARCHAR account_id PK "Business key e.g. ACC-00001"
        BIGINT customer_id FK "References customer"
        DECIMAL balance "CHECK >= 0"
        VARCHAR currency "DEFAULT INR"
        VARCHAR status "CHECK IN ACTIVE INACTIVE CLOSED"
        BIGINT version "Optimistic lock counter"
        TIMESTAMP created_at "Immutable"
        TIMESTAMP updated_at "Updated on every mutation"
    }

    BANK_TRANSACTION {
        VARCHAR transaction_id PK "Client-supplied UUID"
        VARCHAR type "CHECK IN DEPOSIT WITHDRAWAL TRANSFER"
        VARCHAR source_account_id FK "NULL for deposits"
        VARCHAR destination_account_id FK "NULL for withdrawals"
        DECIMAL amount "CHECK > 0"
        VARCHAR status "CHECK IN SUCCESS FAILED REJECTED"
        VARCHAR channel "ATM INTERNET MOBILE BRANCH SYSTEM"
        TIMESTAMP created_at "DEFAULT CURRENT_TIMESTAMP"
    }

    TRANSACTION_AUDIT {
        BIGSERIAL audit_id PK "Auto-generated"
        VARCHAR transaction_id FK "Links to the transaction"
        VARCHAR thread_name "Which worker thread processed this"
        BIGINT duration_ms "End-to-end processing time"
        VARCHAR execution_status "SUCCESS or FAILED"
        TIMESTAMP created_at "DEFAULT CURRENT_TIMESTAMP"
    }

    FAILED_TRANSACTION {
        BIGSERIAL failure_id PK "Auto-generated"
        VARCHAR transaction_id FK "Links to the transaction"
        VARCHAR error_category "Enumerated error type"
        TEXT failure_reason "Human-readable detail"
        TIMESTAMP failed_at "DEFAULT CURRENT_TIMESTAMP"
    }
```

### Reading the Diagram

- `||--o{` means "one to many" — one customer has zero or more accounts.
- `||--o|` means "one to zero-or-one" — a transaction may or may not have a failure record (only failed transactions do).
- `PK` = Primary Key, `FK` = Foreign Key, `UK` = Unique Key.

---

## 5. Table-by-Table Design

### 5.1 `customer` — Who Owns the Accounts

| Column        | Type           | Constraints                          | Purpose                                                                                                                   |
|:--------------|:---------------|:-------------------------------------|:--------------------------------------------------------------------------------------------------------------------------|
| `customer_id` | `BIGSERIAL`    | `PRIMARY KEY`                        | Auto-incrementing surrogate key. Used for all internal joins.                                                             |
| `national_id` | `VARCHAR(20)`  | `NOT NULL UNIQUE`                    | Natural identifier (Aadhaar, PAN, passport number). The `UNIQUE` constraint ensures one person can't be registered twice. |
| `full_name`   | `VARCHAR(100)` | `NOT NULL`                           | Display name. We store it denormalized as a single field (not first/last) for simplicity.                                 |
| `email`       | `VARCHAR(100)` | Nullable                             | Optional contact info.                                                                                                    |
| `phone`       | `VARCHAR(15)`  | Nullable                             | Optional.                                                                                                                 |
| `created_at`  | `TIMESTAMP`    | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Immutable registration timestamp. Never update this.                                                                      |

**Why `BIGSERIAL` and not `INT`?**: `INT` maxes out at ~2.1 billion. `BIGSERIAL` goes to ~9.2 quintillion. In a banking context, you never want to hit a primary key ceiling. The storage cost difference is 4 bytes vs 8 bytes per row — negligible.

**Why both `customer_id` (surrogate) and `national_id` (natural)?**: The surrogate key is for internal use — it's compact, fast to join on, and never changes. The natural key (`national_id`) is for business uniqueness — it ensures we don't create two customer records for the same person. They serve different purposes.

---

### 5.2 `account` — Where the Money Lives

| Column        | Type            | Constraints                                                                     | Purpose                                                                                                                                                          |
|:--------------|:----------------|:--------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `account_id`  | `VARCHAR(20)`   | `PRIMARY KEY`                                                                   | Business-meaningful identifier like `ACC-00001`. Not auto-generated — created by account-opening logic.                                                          |
| `customer_id` | `BIGINT`        | `NOT NULL REFERENCES customer(customer_id)`                                     | Which customer owns this account.                                                                                                                                |
| `balance`     | `DECIMAL(15,2)` | `NOT NULL DEFAULT 0.00`, `CHECK (balance >= 0)`                                 | Current available balance. **The CHECK constraint is the most important constraint in the entire database.**                                                     |
| `currency`    | `VARCHAR(3)`    | `NOT NULL DEFAULT 'INR'`                                                        | ISO 4217 currency code.                                                                                                                                          |
| `status`      | `VARCHAR(10)`   | `NOT NULL DEFAULT 'ACTIVE'`, `CHECK (status IN ('ACTIVE','INACTIVE','CLOSED'))` | Account lifecycle state.                                                                                                                                         |
| `version`     | `BIGINT`        | `NOT NULL DEFAULT 0`                                                            | Optimistic locking counter. Hibernate increments this on every update. If two transactions read version 5 and both try to write version 6, the second one fails. |
| `created_at`  | `TIMESTAMP`     | `NOT NULL DEFAULT CURRENT_TIMESTAMP`                                            | When the account was opened. Immutable.                                                                                                                          |
| `updated_at`  | `TIMESTAMP`     | `NOT NULL DEFAULT CURRENT_TIMESTAMP`                                            | Last modification time. Updated by a trigger or application code on every balance change.                                                                        |

> [!CAUTION]
> **`CHECK (balance >= 0)` is your database-level safety net.** Here's the scenario it protects against: Imagine your Java code has a race condition bug that you haven't caught yet. Two threads both read a balance of ₹10,000 and both try to subtract ₹7,000. Without the CHECK constraint, both UPDATEs succeed and the balance becomes −₹4,000. With the CHECK constraint, the second UPDATE is **rejected by the database** with a constraint violation error. Your data stays correct even though your code has a bug. This is called **defense in depth**.

**Why `VARCHAR(20)` for `account_id` and not `BIGSERIAL`?**: In banking, account numbers are business-meaningful (they may encode branch codes, account types, or check digits). They're issued by business logic, not auto-increment. If your assignment allows auto-generated IDs, you can use `BIGSERIAL`, but `VARCHAR` is more realistic.

**Why a `version` column?**: This enables **optimistic locking**. It's a secondary defense mechanism alongside our primary pessimistic locking (`SELECT ... FOR UPDATE`). Even if the pessimistic lock somehow fails (e.g., due to a misconfigured transaction boundary), the version check will catch the conflict. Belt and suspenders.

---

### 5.3 `bank_transaction` — The Immutable Ledger

> [!NOTE]
> We name this table `bank_transaction` rather than `transaction` because `TRANSACTION` is a reserved keyword in SQL. While PostgreSQL handles unquoted usage, MySQL and other databases may not. Using `bank_transaction` avoids subtle bugs and makes your DDL portable.

| Column                   | Type            | Constraints                                                       | Purpose                                                                                                                                                 |
|:-------------------------|:----------------|:------------------------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------|
| `transaction_id`         | `VARCHAR(36)`   | `PRIMARY KEY`                                                     | UUID string supplied by the client. This is the idempotency key — if a client retries with the same ID, the PK constraint rejects the duplicate INSERT. |
| `type`                   | `VARCHAR(12)`   | `NOT NULL`, `CHECK (type IN ('DEPOSIT','WITHDRAWAL','TRANSFER'))` | What kind of transaction this is. Determines which account columns are populated.                                                                       |
| `source_account_id`      | `VARCHAR(20)`   | `REFERENCES account(account_id)`                                  | The account being debited. **NULL for deposits** (money comes from outside the system).                                                                 |
| `destination_account_id` | `VARCHAR(20)`   | `REFERENCES account(account_id)`                                  | The account being credited. **NULL for withdrawals** (money leaves the system).                                                                         |
| `amount`                 | `DECIMAL(15,2)` | `NOT NULL`, `CHECK (amount > 0)`                                  | Transaction amount. Always positive — the direction is determined by `type` and which account columns are populated, not by the sign of the amount.     |
| `status`                 | `VARCHAR(10)`   | `NOT NULL`, `CHECK (status IN ('SUCCESS','FAILED','REJECTED'))`   | Final outcome. Once written, **this row is never updated** — it's an immutable ledger entry.                                                            |
| `channel`                | `VARCHAR(10)`   | `DEFAULT 'SYSTEM'`                                                | Which channel initiated the transaction (ATM, INTERNET, MOBILE, BRANCH, SYSTEM).                                                                        |
| `created_at`             | `TIMESTAMP`     | `NOT NULL DEFAULT CURRENT_TIMESTAMP`                              | When the transaction was processed.                                                                                                                     |

**Why is `transaction_id` a `VARCHAR(36)` and not auto-generated?**:  
This is the cornerstone of **idempotency**. The client generates a UUID (e.g., `550e8400-e29b-41d4-a716-446655440000`) before submitting the transaction. If the network drops the response and the client retries with the same UUID, the database rejects the second INSERT because the PRIMARY KEY already exists. If we used auto-generated IDs, every retry would create a new row — double-debiting the customer.

**Why are `source_account_id` and `destination_account_id` nullable?**:  
Because not every transaction type needs both:

| Type       | `source_account_id`       | `destination_account_id`   |
|:-----------|:--------------------------|:---------------------------|
| DEPOSIT    | NULL                      | The account being credited |
| WITHDRAWAL | The account being debited | NULL                       |
| TRANSFER   | The sender                | The receiver               |

You could add a CHECK constraint to enforce this:
```sql
CONSTRAINT chk_txn_account_logic CHECK (
    (type = 'DEPOSIT'    AND source_account_id IS NULL     AND destination_account_id IS NOT NULL) OR
    (type = 'WITHDRAWAL' AND source_account_id IS NOT NULL AND destination_account_id IS NULL)     OR
    (type = 'TRANSFER'   AND source_account_id IS NOT NULL AND destination_account_id IS NOT NULL
                          AND source_account_id <> destination_account_id)
)
```
This is advanced but demonstrates thoroughness. It makes it impossible to INSERT a TRANSFER that sends money to itself, or a DEPOSIT with no destination.

**Why is this table immutable (never UPDATE)?**:  
Financial ledgers are append-only by design. If you need to "reverse" a transaction, you create a new compensating transaction (a credit to undo a debit), you don't modify the original row. This provides a complete audit trail that regulators and auditors require.

---

### 5.4 `transaction_audit` — Operational Execution Metadata

| Column             | Type          | Constraints                                            | Purpose                                                                                                                 |
|:-------------------|:--------------|:-------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------|
| `audit_id`         | `BIGSERIAL`   | `PRIMARY KEY`                                          | Auto-generated surrogate key.                                                                                           |
| `transaction_id`   | `VARCHAR(36)` | `NOT NULL REFERENCES bank_transaction(transaction_id)` | Links to the transaction this audit record describes.                                                                   |
| `thread_name`      | `VARCHAR(50)` |                                                        | Which Java thread processed this transaction (e.g., `txn-worker-7`). Essential for diagnosing thread contention issues. |
| `duration_ms`      | `BIGINT`      |                                                        | End-to-end processing time in milliseconds. Used for latency analysis and SLA monitoring.                               |
| `execution_status` | `VARCHAR(10)` |                                                        | `SUCCESS` or `FAILED`. Mirrors the transaction status but stored here for independent querying.                         |
| `created_at`       | `TIMESTAMP`   | `NOT NULL DEFAULT CURRENT_TIMESTAMP`                   | When this audit record was created.                                                                                     |

**Why is this a separate table and not additional columns on `bank_transaction`?**:  
Separation of concerns. The `bank_transaction` table is the **business ledger** — it records *what happened financially*. The `transaction_audit` table records *how the system processed it* — which thread, how long it took, etc. These serve different audiences:

- Business analysts and auditors query `bank_transaction`.
- Performance engineers and SREs query `transaction_audit`.

Mixing them violates the Single Responsibility Principle at the data modeling level.

---

### 5.5 `failed_transaction` — Failure Forensics

| Column           | Type          | Constraints                                            | Purpose                                                                                                       |
|:-----------------|:--------------|:-------------------------------------------------------|:--------------------------------------------------------------------------------------------------------------|
| `failure_id`     | `BIGSERIAL`   | `PRIMARY KEY`                                          | Auto-generated.                                                                                               |
| `transaction_id` | `VARCHAR(36)` | `NOT NULL REFERENCES bank_transaction(transaction_id)` | Which transaction failed.                                                                                     |
| `error_category` | `VARCHAR(30)` | `NOT NULL`                                             | Enumerated error type. Must be one of a known set for grouping.                                               |
| `failure_reason` | `TEXT`        |                                                        | Human-readable detail (e.g., "Account ACC-00042 balance ₹3,000.00 insufficient for withdrawal of ₹7,000.00"). |
| `failed_at`      | `TIMESTAMP`   | `NOT NULL DEFAULT CURRENT_TIMESTAMP`                   | When the failure occurred.                                                                                    |

**Defined Error Categories**:

| `error_category` Value  | When It's Used                                                        |
|:------------------------|:----------------------------------------------------------------------|
| `INSUFFICIENT_FUNDS`    | Withdrawal or transfer where source balance < amount.                 |
| `ACCOUNT_NOT_FOUND`     | Referenced account ID doesn't exist in the `account` table.           |
| `ACCOUNT_INACTIVE`      | Account exists but `status` is `INACTIVE` or `CLOSED`.                |
| `DUPLICATE_TRANSACTION` | `transaction_id` already exists (idempotency rejection).              |
| `INVALID_AMOUNT`        | Amount is zero, negative, or malformed.                               |
| `SELF_TRANSFER`         | Transfer where source and destination are the same account.           |
| `INTERNAL_ERROR`        | Unexpected system error (database timeout, connection failure, etc.). |

> [!TIP]
> Using a closed set of error categories (not freeform strings) enables the analytical query "Failed Transactions Grouped by Reason" to produce clean, aggregatable results. If you used freeform error messages, you'd get hundreds of unique strings that can't be meaningfully grouped.

---

## 6. Complete DDL Script

This is the production-ready `schema.sql` file. Copy this exactly.

```sql
-- ============================================================
-- BANKING TRANSACTION SYSTEM — DATABASE SCHEMA
-- Target: PostgreSQL 16+
-- Encoding: UTF-8
-- ============================================================

-- ──────────────────────────────────────────────────────────────
-- TABLE: customer
-- Purpose: Identity records for banking customers
-- ──────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS customer (
    customer_id     BIGSERIAL       PRIMARY KEY,
    national_id     VARCHAR(20)     NOT NULL UNIQUE,
    full_name       VARCHAR(100)    NOT NULL,
    email           VARCHAR(100),
    phone           VARCHAR(15),
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE  customer IS 'Banking customer identity records';
COMMENT ON COLUMN customer.national_id IS 'Unique government-issued identifier (Aadhaar/PAN)';

-- ──────────────────────────────────────────────────────────────
-- TABLE: account
-- Purpose: Financial accounts holding customer balances
-- Critical: CHECK constraint on balance prevents overdrafts
-- ──────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS account (
    account_id      VARCHAR(20)     PRIMARY KEY,
    customer_id     BIGINT          NOT NULL REFERENCES customer(customer_id),
    balance         DECIMAL(15,2)   NOT NULL DEFAULT 0.00,
    currency        VARCHAR(3)      NOT NULL DEFAULT 'INR',
    status          VARCHAR(10)     NOT NULL DEFAULT 'ACTIVE',
    version         BIGINT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_balance_non_negative CHECK (balance >= 0),
    CONSTRAINT chk_account_status       CHECK (status IN ('ACTIVE', 'INACTIVE', 'CLOSED'))
);

COMMENT ON TABLE  account IS 'Customer financial accounts with balance invariant enforcement';
COMMENT ON COLUMN account.balance IS 'Current available balance — CHECK constraint prevents negative values';
COMMENT ON COLUMN account.version IS 'Optimistic locking counter — incremented on every balance mutation';

-- ──────────────────────────────────────────────────────────────
-- TABLE: bank_transaction
-- Purpose: Immutable financial ledger of all transactions
-- Critical: PK on transaction_id enforces idempotency
-- ──────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS bank_transaction (
    transaction_id          VARCHAR(36)     PRIMARY KEY,
    type                    VARCHAR(12)     NOT NULL,
    source_account_id       VARCHAR(20)     REFERENCES account(account_id),
    destination_account_id  VARCHAR(20)     REFERENCES account(account_id),
    amount                  DECIMAL(15,2)   NOT NULL,
    status                  VARCHAR(10)     NOT NULL,
    channel                 VARCHAR(10)     NOT NULL DEFAULT 'SYSTEM',
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_txn_type    CHECK (type   IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER')),
    CONSTRAINT chk_txn_status  CHECK (status IN ('SUCCESS', 'FAILED', 'REJECTED')),
    CONSTRAINT chk_txn_amount  CHECK (amount > 0),
    CONSTRAINT chk_txn_account_logic CHECK (
        (type = 'DEPOSIT'    AND source_account_id IS NULL
                              AND destination_account_id IS NOT NULL) OR
        (type = 'WITHDRAWAL' AND source_account_id IS NOT NULL
                              AND destination_account_id IS NULL)     OR
        (type = 'TRANSFER'   AND source_account_id IS NOT NULL
                              AND destination_account_id IS NOT NULL
                              AND source_account_id <> destination_account_id)
    )
);

COMMENT ON TABLE  bank_transaction
    IS 'Immutable financial transaction ledger — append-only, never UPDATE';
COMMENT ON COLUMN bank_transaction.transaction_id
    IS 'Client-supplied UUID — primary idempotency enforcement mechanism';

-- ──────────────────────────────────────────────────────────────
-- TABLE: transaction_audit
-- Purpose: Operational execution metadata for performance analysis
-- ──────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS transaction_audit (
    audit_id            BIGSERIAL       PRIMARY KEY,
    transaction_id      VARCHAR(36)     NOT NULL
                        REFERENCES bank_transaction(transaction_id),
    thread_name         VARCHAR(50),
    duration_ms         BIGINT,
    execution_status    VARCHAR(10),
    created_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE transaction_audit
    IS 'Performance and execution metadata — which thread, how long, outcome';

-- ──────────────────────────────────────────────────────────────
-- TABLE: failed_transaction
-- Purpose: Detailed failure forensics for rejected transactions
-- ──────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS failed_transaction (
    failure_id          BIGSERIAL       PRIMARY KEY,
    transaction_id      VARCHAR(36)     NOT NULL
                        REFERENCES bank_transaction(transaction_id),
    error_category      VARCHAR(30)     NOT NULL,
    failure_reason      TEXT,
    failed_at           TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE  failed_transaction
    IS 'Structured failure records for analytics and diagnostics';
COMMENT ON COLUMN failed_transaction.error_category
    IS 'Enumerated: INSUFFICIENT_FUNDS, ACCOUNT_NOT_FOUND, ACCOUNT_INACTIVE, DUPLICATE_TRANSACTION, INVALID_AMOUNT, SELF_TRANSFER, INTERNAL_ERROR';

-- ──────────────────────────────────────────────────────────────
-- INDEXES
-- Purpose: Accelerate the 5 required analytical queries and
--          common transactional lookups
-- ──────────────────────────────────────────────────────────────

-- Supports: Customer portfolio lookup (find all accounts for a customer)
CREATE INDEX IF NOT EXISTS idx_account_customer
    ON account(customer_id);

-- Supports: Query 1 (Top 10 by volume), Query 5 (Customer history)
CREATE INDEX IF NOT EXISTS idx_txn_source_account
    ON bank_transaction(source_account_id, created_at DESC);

-- Supports: Query 1 (Top 10 by volume), Query 5 (Customer history)
CREATE INDEX IF NOT EXISTS idx_txn_dest_account
    ON bank_transaction(destination_account_id, created_at DESC);

-- Supports: Query 3 (Daily amounts by type), filtering by status
-- Partial index: only indexes successful transactions
CREATE INDEX IF NOT EXISTS idx_txn_success_type
    ON bank_transaction(status, type, created_at DESC)
    WHERE status = 'SUCCESS';

-- Supports: Query 2 (Failed transactions grouped by reason)
CREATE INDEX IF NOT EXISTS idx_failed_category
    ON failed_transaction(error_category);

-- Supports: Audit duration analysis
CREATE INDEX IF NOT EXISTS idx_audit_txn_id
    ON transaction_audit(transaction_id);

-- ──────────────────────────────────────────────────────────────
-- TRIGGER: Auto-update updated_at on account balance change
-- ──────────────────────────────────────────────────────────────
CREATE OR REPLACE FUNCTION update_account_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE TRIGGER trg_account_updated_at
    BEFORE UPDATE ON account
    FOR EACH ROW
    EXECUTE FUNCTION update_account_timestamp();
```

---

## 7. Constraint Philosophy

Every constraint in this schema exists because removing it would allow a specific, concrete data corruption scenario:

| Constraint | Table | What Corruption It Prevents |
|:---|:---|:---|
| `chk_balance_non_negative` | `account` | Account balance going negative due to race conditions or application bugs. |
| `chk_txn_amount` (`> 0`) | `bank_transaction` | Zero-amount or negative-amount transactions polluting the ledger. |
| `chk_txn_type` | `bank_transaction` | Invalid transaction types (typos, injection) entering the ledger. |
| `chk_txn_status` | `bank_transaction` | Undefined status values breaking reporting queries. |
| `chk_account_status` | `account` | Invalid status values breaking business logic (e.g., `status = 'ACTVE'` typo bypasses the "is account active?" check). |
| `chk_txn_account_logic` | `bank_transaction` | A DEPOSIT having a source account (makes no sense), a TRANSFER to itself, or a WITHDRAWAL with no source account. |
| `PRIMARY KEY` on `transaction_id` | `bank_transaction` | Duplicate transactions — the database-level idempotency guarantee. |
| `UNIQUE` on `national_id` | `customer` | Duplicate customer registrations. |
| `FOREIGN KEY` on `customer_id` | `account` | Orphan accounts with no owner. |
| `FOREIGN KEY` on `source/dest_account_id` | `bank_transaction` | Transactions referencing non-existent accounts. |
| `FOREIGN KEY` on `transaction_id` | `transaction_audit`, `failed_transaction` | Audit/failure records floating without a parent transaction. |

---

## 8. Indexing Strategy

### 8.1 How Database Indexes Work

An index is a **separate data structure** (usually a B-tree in PostgreSQL) that the database maintains alongside your table. It's like the index at the back of a textbook — instead of reading every page to find "concurrency", you look up "concurrency" in the index and jump directly to page 247.

**Without an index**: The database performs a **Sequential Scan** (Seq Scan) — it reads every single row in the table and checks if it matches your WHERE clause. For a 50,000-row table, that's 50,000 row reads.

**With an index**: The database performs an **Index Scan** — it traverses the B-tree (typically 3–4 levels deep regardless of table size), finds the matching rows in logarithmic time, and reads only those rows. For 50,000 rows, that's about 16 reads instead of 50,000.

### 8.2 Our Index Decisions Explained

| Index Name | Columns | Which Query It Serves | Why These Columns in This Order |
|:---|:---|:---|:---|
| `idx_account_customer` | `account(customer_id)` | Query 5: Customer txn history | The WHERE clause filters by `customer_id`. Without this, finding all accounts for a customer requires scanning every account row. |
| `idx_txn_source_account` | `bank_transaction(source_account_id, created_at DESC)` | Queries 1, 4, 5 | First narrows to a specific account, then orders by time. The `DESC` matches our `ORDER BY created_at DESC` so PostgreSQL reads the index forward. |
| `idx_txn_dest_account` | `bank_transaction(destination_account_id, created_at DESC)` | Queries 1, 5 | Same logic as above, for the destination side. |
| `idx_txn_success_type` | `bank_transaction(status, type, created_at DESC) WHERE status = 'SUCCESS'` | Query 3 | **Partial index** — only indexes successful transactions. Since most analytical queries filter on `status = 'SUCCESS'`, this index is smaller and faster. |
| `idx_failed_category` | `failed_transaction(error_category)` | Query 2 | Groups failures by category. Without this, the GROUP BY requires a sequential scan. |
| `idx_audit_txn_id` | `transaction_audit(transaction_id)` | Joining audits to txns | Fast lookup of audit records for a given transaction. |

### 8.3 What NOT to Index

- **`bank_transaction.amount`**: We never filter or sort by amount alone. An index here would slow down INSERTs for zero benefit.
- **`customer.full_name`**: We never search by name in this application.
- **Every column**: Each index slows down INSERT/UPDATE operations because the database must update both the table and the index. Only index columns that appear in WHERE, JOIN, ORDER BY, or GROUP BY clauses of queries you actually run.

---

## 9. Locking at the Database Layer

### 9.1 What `SELECT ... FOR UPDATE` Actually Does

When your Java code calls `findByIdForUpdate("ACC-001")`, Spring Data JPA / Hibernate translates this to:

```sql
SELECT * FROM account WHERE account_id = 'ACC-001' FOR UPDATE;
```

Here's what happens at the PostgreSQL level:

1. PostgreSQL finds the row for `ACC-001`.
2. It places an **exclusive row-level lock** on that row.
3. The lock is held until the current transaction either `COMMIT`s or `ROLLBACK`s.
4. If another transaction tries to `SELECT ... FOR UPDATE` the same row while the lock is held, **that transaction blocks** (waits) until the lock is released.
5. Regular `SELECT` statements (without `FOR UPDATE`) are **not blocked** — this is because PostgreSQL uses MVCC (Multi-Version Concurrency Control). Readers see a consistent snapshot and don't wait for writers.

### 9.2 The Deadlock Scenario (and How We Prevent It)

```mermaid
sequenceDiagram
    participant T1 as Thread 1 Transfer A to B
    participant DB as PostgreSQL
    participant T2 as Thread 2 Transfer B to A

    Note over T1,T2: WITHOUT ordered locking — DEADLOCK

    T1->>DB: LOCK row A
    DB-->>T1: Row A locked
    T2->>DB: LOCK row B
    DB-->>T2: Row B locked
    T1->>DB: LOCK row B
    Note over T1,DB: BLOCKED — T2 holds B
    T2->>DB: LOCK row A
    Note over T2,DB: BLOCKED — T1 holds A
    Note over T1,T2: DEADLOCK — both waiting forever
```

```mermaid
sequenceDiagram
    participant T1 as Thread 1 Transfer A to B
    participant DB as PostgreSQL
    participant T2 as Thread 2 Transfer B to A

    Note over T1,T2: WITH ordered locking — always lock A first — NO DEADLOCK

    T1->>DB: LOCK row A (smaller ID first)
    DB-->>T1: Row A locked
    T2->>DB: LOCK row A (smaller ID first)
    Note over T2,DB: WAITS — T1 holds A
    T1->>DB: LOCK row B
    DB-->>T1: Row B locked
    T1->>DB: UPDATE A debit, UPDATE B credit, COMMIT
    DB-->>T1: Done — locks released
    DB-->>T2: Row A lock acquired
    T2->>DB: LOCK row B
    DB-->>T2: Row B locked
    T2->>DB: UPDATE B debit, UPDATE A credit, COMMIT
    DB-->>T2: Done
```

The rule is simple: **always lock the account with the smaller ID first**. This establishes a total ordering on lock acquisition, which is a mathematically proven method for preventing deadlocks (see: Coffman conditions — breaking the "circular wait" condition).

### 9.3 PostgreSQL's Built-in Deadlock Detection

Even if you make a mistake and don't implement ordered locking, PostgreSQL has a built-in deadlock detector. By default, it checks every 1 second (`deadlock_timeout = 1s`). When it detects a deadlock, it **aborts one of the transactions** with this error:

```
ERROR: deadlock detected
DETAIL: Process 1234 waits for ShareLock on transaction 5678;
        blocked by process 5679.
```

However, relying on the deadlock detector is **unacceptable in production**:
- It introduces a 1-second delay before the deadlock is resolved.
- One of the transactions is aborted and must be retried.
- Under high concurrency, frequent deadlocks destroy throughput.

Ordered locking eliminates deadlocks entirely at zero runtime cost.

---

## 10. The 5 Required Analytical Queries

### Query 1: Top 10 Accounts by Transaction Volume

```sql
-- Uses UNION ALL to avoid OR-join anti-pattern that defeats index usage
WITH account_transactions AS (
    SELECT source_account_id AS account_id, amount
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND source_account_id IS NOT NULL
    UNION ALL
    SELECT destination_account_id AS account_id, amount
    FROM bank_transaction
    WHERE status = 'SUCCESS' AND destination_account_id IS NOT NULL
)
SELECT
    at.account_id,
    c.full_name           AS customer_name,
    COUNT(*)              AS transaction_count,
    SUM(at.amount)        AS total_volume
FROM account_transactions at
JOIN account a  ON at.account_id = a.account_id
JOIN customer c ON a.customer_id = c.customer_id
GROUP BY at.account_id, c.full_name
ORDER BY total_volume DESC
LIMIT 10;
```

> [!TIP]
> **Why `UNION ALL` instead of `JOIN ... ON (src = id OR dest = id)`?** The OR-join forces PostgreSQL to abandon index usage and fall back to a sequential scan. By splitting into two indexed lookups and combining with `UNION ALL`, each sub-query uses its respective index. This is a standard SQL optimization technique.

### Query 2: Failed Transactions Grouped by Reason

```sql
SELECT
    ft.error_category,
    COUNT(*)                           AS failure_count,
    ROUND(COUNT(*) * 100.0 /
          SUM(COUNT(*)) OVER (), 2)    AS percentage,
    MIN(ft.failed_at)                  AS first_occurrence,
    MAX(ft.failed_at)                  AS latest_occurrence
FROM failed_transaction ft
GROUP BY ft.error_category
ORDER BY failure_count DESC;
```

### Query 3: Daily Transaction Volume by Type

```sql
SELECT
    DATE(bt.created_at)    AS transaction_date,
    bt.type                AS transaction_type,
    COUNT(*)               AS total_count,
    SUM(bt.amount)         AS total_amount,
    AVG(bt.amount)         AS average_amount,
    MIN(bt.amount)         AS min_amount,
    MAX(bt.amount)         AS max_amount
FROM bank_transaction bt
WHERE bt.status = 'SUCCESS'
GROUP BY DATE(bt.created_at), bt.type
ORDER BY transaction_date DESC, total_amount DESC;
```

### Query 4: Accounts with More Than N Transactions

```sql
SELECT
    a.account_id,
    c.full_name            AS customer_name,
    a.balance              AS current_balance,
    a.status               AS account_status,
    COUNT(bt.transaction_id) AS transaction_count
FROM account a
JOIN customer c            ON a.customer_id = c.customer_id
JOIN bank_transaction bt   ON a.account_id  = bt.source_account_id
WHERE bt.status = 'SUCCESS'
GROUP BY a.account_id, c.full_name, a.balance, a.status
HAVING COUNT(bt.transaction_id) > :minCount
ORDER BY transaction_count DESC;
```

### Query 5: Complete Transaction History for a Customer

```sql
WITH customer_accounts AS (
    SELECT account_id FROM account WHERE customer_id = :customerId
)
SELECT
    bt.transaction_id,
    bt.created_at,
    bt.type,
    bt.source_account_id,
    bt.destination_account_id,
    bt.amount,
    bt.status,
    bt.channel,
    CASE
        WHEN bt.source_account_id IN (SELECT account_id FROM customer_accounts)
            THEN 'DEBIT'
        ELSE 'CREDIT'
    END AS direction
FROM bank_transaction bt
WHERE bt.source_account_id      IN (SELECT account_id FROM customer_accounts)
   OR bt.destination_account_id IN (SELECT account_id FROM customer_accounts)
ORDER BY bt.created_at DESC;
```

---

## 11. EXPLAIN ANALYZE Methodology

### 11.1 How to Run

For each of the 5 queries, prefix with:
```sql
EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT)
-- paste query here
;
```

### 11.2 What to Look For

| Term in Output | Meaning | Good or Bad? |
|:---|:---|:---|
| `Seq Scan` | Reading every row in the table | 🔴 Bad for large tables |
| `Index Scan using idx_...` | Using the index to find rows | 🟢 Good |
| `Index Only Scan` | Answering entirely from the index | 🟢🟢 Best |
| `Bitmap Heap Scan` | Index → bitmap → table reads | 🟡 OK for many matching rows |
| `Hash Join` | Hash table on one join side | 🟢 Good for equality joins |
| `Nested Loop` | Loop over outer, scan inner each time | 🔴 Bad without an inner index |
| `Sort Method: external merge` | Sorting spilled to disk | 🟡 Increase `work_mem` |
| `Buffers: shared hit=42` | Pages from cache | Hits = fast (memory) |
| `Buffers: shared read=1823` | Pages from disk | Reads = slow (disk I/O) |

### 11.3 Before/After Template

Present this for each query in your submission:

```
Query: Top 10 Accounts by Transaction Volume
═════════════════════════════════════════════
BEFORE indexes:
  Seq Scan on bank_transaction → Hash Join → Sort
  Execution Time: 245.831 ms
  Buffers: shared read=1823

AFTER indexes:
  Index Scan using idx_txn_source_account → Hash Join → Sort
  Execution Time: 12.456 ms
  Buffers: shared hit=89

Improvement: ~20x faster
Explanation: The composite index on (source_account_id, created_at)
eliminates 95% of unnecessary row reads.
```

---

## 12. Seed Data Strategy

| Entity | Count | Rationale |
|:---|:---|:---|
| Customers | 100 | Enough for realistic distribution |
| Accounts | 200 | ~2 accounts per customer (savings + current) |
| Initial balance | ₹50,000 – ₹500,000 per account | High enough to absorb 50k transactions without mass insufficient-funds failures |

> [!IMPORTANT]
> Include at least 2–3 `INACTIVE` accounts in your seed data. Your concurrent processing tests need to verify that transactions against inactive accounts are properly rejected.

---

## 13. Database Configuration Tuning

### HikariCP Connection Pool (Spring Side)

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 20        # Max simultaneous DB connections
      minimum-idle: 5              # Keep 5 connections ready at all times
      connection-timeout: 30000    # Wait max 30s for a connection from the pool
      idle-timeout: 600000         # Close idle connections after 10 minutes
      max-lifetime: 1800000        # Recycle connections every 30 minutes
      leak-detection-threshold: 60000  # Log warning if connection held > 60s
```

**Why `maximum-pool-size: 20`?**: A common formula is `pool_size = (2 × CPU_cores) + disk_spindles`. For 8 cores with SSD, that's roughly 17–20. Oversizing **hurts** performance — PostgreSQL incurs overhead managing too many concurrent connections.

**Relationship to thread pool size**: `thread_pool_size ≈ connection_pool_size` for a database-bound workload. 20 threads with 10 connections means half your threads just wait for a connection.

---

## 14. Common Mistakes & How to Avoid Them

| # | Mistake | Consequence | Correct Approach |
|:---|:---|:---|:---|
| 1 | Using `FLOAT` / `DOUBLE` for money | Rounding errors accumulate; books don't reconcile. | Always `DECIMAL(15,2)`. |
| 2 | Auto-generated `BIGSERIAL` for `transaction_id` | Every retry creates a new row. No idempotency. | Client-supplied UUID as PRIMARY KEY. |
| 3 | Naming the table `transaction` | Reserved SQL keyword. Breaks in MySQL, causes confusing errors. | Name it `bank_transaction`. |
| 4 | Omitting `CHECK (balance >= 0)` | Race conditions can cause negative balances. | Add the constraint — it's your safety net. |
| 5 | Using `ON DELETE CASCADE` on account → transaction FK | Deleting an account deletes its entire transaction history. | Use default `ON DELETE RESTRICT`. |
| 6 | Indexing every column | Each index slows INSERT/UPDATE for 50k inserts. | Only index columns in WHERE/JOIN/GROUP BY/ORDER BY. |
| 7 | No `IF NOT EXISTS` on CREATE statements | App crashes on restart. | Add it everywhere. |
| 8 | Freeform text in `error_category` | "Grouped by reason" query returns hundreds of unique strings. | Use a closed enum set. |
| 9 | Letting Hibernate generate schema (`ddl-auto: create`) | Loses CHECK constraints, partial indexes, triggers, comments. | Use `ddl-auto: validate` + `schema.sql`. |
| 10 | Forgetting to seed `INACTIVE` accounts | Evaluator tests inactive account handling and finds no test coverage. | Seed them and write tests. |
