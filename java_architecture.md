# JAVA APPLICATION ARCHITECTURE DOCUMENT
## Multi-Threaded Banking Transaction Processing System

**Author**: Senior Java Developer — Engineering Team  
**Audience**: Intern / Junior Developer  
**Version**: 1.0  
**Last Updated**: November 2026

---

## Table of Contents

1. [Project Setup & Dependencies](#1-project-setup--dependencies)
2. [Package Structure & Layered Architecture](#2-package-structure--layered-architecture)
3. [Enums — The Type-Safety Foundation](#3-enums--the-type-safety-foundation)
4. [Entity Layer — JPA Mappings](#4-entity-layer--jpa-mappings)
5. [DTO Layer — Input/Output Contracts](#5-dto-layer--inputoutput-contracts)
6. [Repository Layer — Data Access & Locking](#6-repository-layer--data-access--locking)
7. [Exception Hierarchy — Structured Error Handling](#7-exception-hierarchy--structured-error-handling)
8. [Service Layer — The Transaction Engine (CORE)](#8-service-layer--the-transaction-engine)
9. [Concurrency Deep-Dive — Thread Safety & Deadlock Prevention](#9-concurrency-deep-dive)
10. [Thread Pool Configuration](#10-thread-pool-configuration)
11. [Logging Architecture — MDC & Dual Audit](#11-logging-architecture)
12. [Testing Strategy — Unit, Integration & Concurrency](#12-testing-strategy)
13. [50K Load Simulator & Benchmark Harness](#13-50k-load-simulator--benchmark-harness)
14. [Application Configuration](#14-application-configuration)
15. [Common Mistakes & Anti-Patterns](#15-common-mistakes--anti-patterns)

---

## 1. Project Setup & Dependencies

### 1.1 Maven Project (`pom.xml`)

Generate via [start.spring.io](https://start.spring.io) with these coordinates:

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.3.5</version>
</parent>

<properties>
    <java.version>17</java.version>
</properties>

<dependencies>
    <!-- Core Spring Boot -->
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-jpa</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>

    <!-- Database -->
    <dependency>
        <groupId>org.postgresql</groupId>
        <artifactId>postgresql</artifactId>
        <scope>runtime</scope>
    </dependency>

    <!-- Utility -->
    <dependency>
        <groupId>org.projectlombok</groupId>
        <artifactId>lombok</artifactId>
        <optional>true</optional>
    </dependency>

    <!-- Testing -->
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-test</artifactId>
        <scope>test</scope>
    </dependency>
    <dependency>
        <groupId>org.testcontainers</groupId>
        <artifactId>postgresql</artifactId>
        <scope>test</scope>
    </dependency>
    <dependency>
        <groupId>org.testcontainers</groupId>
        <artifactId>junit-jupiter</artifactId>
        <scope>test</scope>
    </dependency>
</dependencies>
```

**What each dependency does**:

| Dependency | Purpose |
|:---|:---|
| `spring-boot-starter-web` | Embedded Tomcat, REST controllers, Jackson JSON serialization |
| `spring-boot-starter-data-jpa` | Hibernate ORM, Spring Data repositories, `@Transactional` support, **HikariCP connection pool** (bundled automatically) |
| `spring-boot-starter-validation` | Bean validation annotations (`@NotNull`, `@Positive`, etc.) |
| `postgresql` | JDBC driver for PostgreSQL connectivity |
| `lombok` | Eliminates boilerplate (`@Getter`, `@Setter`, `@Builder`, `@Slf4j`) |
| `spring-boot-starter-test` | JUnit 5, Mockito, AssertJ — the testing trinity |
| `testcontainers:postgresql` | Spins up a real PostgreSQL Docker container during tests |

---

## 2. Package Structure & Layered Architecture

![Bank Management System — Project Directory & Codebase Structure](docs/images/project-structure.jpg)

```
src/main/java/com/banking/
├── BankingApplication.java            ← Spring Boot entry point
│
├── config/                            ← Configuration beans
│   ├── ThreadPoolConfig.java          ← ExecutorService bean definition
│   └── AppConfig.java                 ← Any other config
│
├── enums/                             ← Type-safe enumerations
│   ├── TransactionType.java           ← DEPOSIT, WITHDRAWAL, TRANSFER
│   ├── TransactionStatus.java         ← SUCCESS, FAILED, REJECTED
│   ├── AccountStatus.java             ← ACTIVE, INACTIVE, CLOSED
│   └── ErrorCategory.java            ← INSUFFICIENT_FUNDS, ACCOUNT_NOT_FOUND, etc.
│
├── entity/                            ← JPA entities (map to DB tables)
│   ├── Customer.java
│   ├── Account.java                   ← Has @Version for optimistic locking
│   ├── BankTransaction.java           ← Maps to bank_transaction table
│   ├── TransactionAudit.java
│   └── FailedTransaction.java
│
├── dto/                               ← Data Transfer Objects (input/output)
│   ├── TransactionRequest.java        ← What the client sends
│   └── TransactionResult.java         ← What we return
│
├── repository/                        ← Spring Data JPA repositories
│   ├── CustomerRepository.java
│   ├── AccountRepository.java         ← Contains findByIdForUpdate()
│   ├── BankTransactionRepository.java
│   ├── TransactionAuditRepository.java
│   └── FailedTransactionRepository.java
│
├── exception/                         ← Custom exception hierarchy
│   ├── BankingException.java          ← Abstract base
│   ├── InsufficientBalanceException.java
│   ├── AccountNotFoundException.java
│   ├── AccountInactiveException.java
│   ├── DuplicateTransactionException.java
│   ├── InvalidTransactionException.java
│   └── GlobalExceptionHandler.java    ← @RestControllerAdvice
│
├── service/                           ← Business logic
│   ├── BankingService.java            ← THE CORE — transaction processing
│   └── AuditService.java             ← Saves audit/failure records (REQUIRES_NEW)
│
└── simulator/                         ← Load testing
    ├── TransactionGenerator.java      ← Generates 50k random transactions
    └── BenchmarkRunner.java           ← Runs benchmarks across thread counts
```

### Why This Structure Matters

```mermaid
flowchart TD
    Client["Client / Load Simulator"]
    Controller["Controller Layer<br/>(REST endpoints)"]
    Service["Service Layer<br/>(BankingService)"]
    AuditSvc["AuditService<br/>(REQUIRES_NEW txn)"]
    Repo["Repository Layer<br/>(Spring Data JPA)"]
    DB["PostgreSQL"]

    Client --> Controller
    Controller --> Service
    Service --> Repo
    Service --> AuditSvc
    AuditSvc --> Repo
    Repo --> DB

    style Service fill:#ff6b6b,stroke:#333,color:#fff
    style AuditSvc fill:#ffa726,stroke:#333,color:#fff
```

Each layer has ONE job:
- Controller: Accept HTTP requests, validate input format, delegate to service, return HTTP responses. Zero business logic here.
- Service (`BankingService`): All business logic — validation, locking, balance mutations, idempotency checks. This is where 70% of your code lives.
- AuditService: Saves audit and failure records in a separate transaction so they persist even when the main transaction rolls back.
- Repository: Data access only. Custom queries for locking. No business logic.
- Entity: Pure data mapping to database tables. No behavior.
- DTO: Input/output contracts. Decoupled from entities.

---

## 3. Enums — The Type-Safety Foundation

### Why Enums and Not Strings

If you use raw strings like `"DEPOSIT"`, `"deposit"`, `"Deposit"`, or `"DEPOSITE"` (typo), your code has four different representations of the same concept, and the compiler catches none of them. With enums, `TransactionType.DEPOSIT` is the only valid form — the compiler enforces it.

```java
public enum TransactionType {
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER
}

public enum TransactionStatus {
    SUCCESS,
    FAILED,
    REJECTED
}

public enum AccountStatus {
    ACTIVE,
    INACTIVE,
    CLOSED
}

public enum ErrorCategory {
    INSUFFICIENT_FUNDS,
    ACCOUNT_NOT_FOUND,
    ACCOUNT_INACTIVE,
    DUPLICATE_TRANSACTION,
    INVALID_AMOUNT,
    SELF_TRANSFER,
    INTERNAL_ERROR
}
```

In your JPA entities, map them with `@Enumerated(EnumType.STRING)`:
```java
@Enumerated(EnumType.STRING)
@Column(nullable = false)
private TransactionType type;
```

Why `EnumType.STRING` and not `EnumType.ORDINAL`?  
`ORDINAL` stores the enum as an integer (0, 1, 2). If someone reorders the enum values in Java, every existing database row silently maps to the wrong type. `STRING` stores the actual name (`"DEPOSIT"`, `"WITHDRAWAL"`) which is immune to reordering.

---

## 4. Entity Layer — JPA Mappings

### 4.1 `Account.java` — The Most Critical Entity

```java
@Entity
@Table(name = "account")
@Getter @Setter @NoArgsConstructor
public class Account {

    @Id
    @Column(name = "account_id", length = 20)
    private String accountId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balance;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AccountStatus status;

    @Version   // ← OPTIMISTIC LOCKING — Hibernate auto-increments on every UPDATE
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
```

Key points to understand:

| Annotation / Decision              | What It Does                                                                                                                                                             | Why It Matters                                                                                                                    |
|:-----------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------|
| `@Version`                         | Hibernate increments this automatically on every `UPDATE`. If two threads read version=5 and both try to write version=6, the second one gets `OptimisticLockException`. | Secondary defense against lost updates — belt and suspenders alongside pessimistic locking.                                       |
| `FetchType.LAZY` on `@ManyToOne`   | Doesn't load the `Customer` object until you explicitly access it.                                                                                                       | Performance — loading the customer for every account operation wastes database round trips when you don't need the customer data. |
| `BigDecimal` for `balance`         | Exact decimal arithmetic. No floating-point rounding errors.                                                                                                             | **Non-negotiable in financial software.** `double` would accumulate rounding errors over 50k transactions.                        |
| `@PrePersist` / `@PreUpdate`       | JPA lifecycle callbacks that auto-set timestamps.                                                                                                                        | Ensures `created_at` is set once on insert and `updated_at` is refreshed on every update without manual code.                     |
| `updatable = false` on `createdAt` | Prevents Hibernate from including `created_at` in UPDATE SQL.                                                                                                            | Creation timestamps are immutable — they record when the record was first created, forever.                                       |

### 4.2 `BankTransaction.java` — The Immutable Ledger Entry

```java
@Entity
@Table(name = "bank_transaction")
@Getter @Setter @NoArgsConstructor
public class BankTransaction {

    @Id
    @Column(name = "transaction_id", length = 36)
    private String transactionId;   // Client-supplied UUID — NOT @GeneratedValue

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private TransactionType type;

    @Column(name = "source_account_id", length = 20)
    private String sourceAccountId;      // NULL for deposits

    @Column(name = "destination_account_id", length = 20)
    private String destinationAccountId; // NULL for withdrawals

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TransactionStatus status;

    @Column(length = 10)
    private String channel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    // Convenience constructor
    public BankTransaction(String transactionId, TransactionType type,
                           String sourceAccountId, String destinationAccountId,
                           BigDecimal amount, TransactionStatus status, String channel) {
        this.transactionId = transactionId;
        this.type = type;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.status = status;
        this.channel = channel;
    }
}
```

**Why NO `@GeneratedValue` on `transactionId`?**  
This is the **idempotency key**. The client generates the UUID before sending the request. If the client retries (network timeout, etc.), it sends the same UUID. The database PRIMARY KEY rejects the duplicate INSERT. If we used `@GeneratedValue`, every retry would get a new ID and create a duplicate financial record.

### 4.3 `TransactionAudit.java` and `FailedTransaction.java`

```java
@Entity
@Table(name = "transaction_audit")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TransactionAudit {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long auditId;

    @Column(name = "transaction_id", nullable = false, length = 36)
    private String transactionId;

    @Column(name = "thread_name", length = 50)
    private String threadName;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "execution_status", length = 10)
    private String executionStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() { this.createdAt = LocalDateTime.now(); }
}

@Entity
@Table(name = "failed_transaction")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FailedTransaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long failureId;

    @Column(name = "transaction_id", nullable = false, length = 36)
    private String transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "error_category", nullable = false, length = 30)
    private ErrorCategory errorCategory;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "failed_at", nullable = false, updatable = false)
    private LocalDateTime failedAt;

    @PrePersist
    protected void onCreate() { this.failedAt = LocalDateTime.now(); }
}
```

---

## 5. DTO Layer — Input/Output Contracts

```java
// What the client sends to us
public record TransactionRequest(
    @NotBlank String transactionId,
    @NotNull  TransactionType type,
    String sourceAccountId,       // nullable (not needed for DEPOSIT)
    String destinationAccountId,  // nullable (not needed for WITHDRAWAL)
    @NotNull @Positive BigDecimal amount,
    String channel
) {}

// What we return to the client
public record TransactionResult(
    String transactionId,
    TransactionStatus status,
    String message,
    long durationMs
) {}
```

**Why Records?**  
Java Records (Java 16+) are immutable, auto-generate `equals()`, `hashCode()`, `toString()`, and have zero boilerplate. They're perfect for DTOs where you never need to modify the data after creation.

**Why separate DTOs from Entities?**  
Entities are tied to Hibernate's lifecycle (managed, detached, etc.) and contain database-specific annotations. DTOs are plain data carriers for the API boundary. Mixing them causes:
- Accidentally serializing lazy-loaded relationships (triggering N+1 queries or `LazyInitializationException`)
- Exposing internal fields (like `version`) to clients
- Tight coupling between your API contract and your database schema

---

## 6. Repository Layer — Data Access & Locking

### 6.1 `AccountRepository` — The Most Critical Repository

```java
public interface AccountRepository extends JpaRepository<Account, String> {

    /**
     * Acquires an EXCLUSIVE ROW LOCK on the account via SELECT ... FOR UPDATE.
     *
     * Any other transaction that tries to lock the same row will BLOCK
     * until this transaction commits or rolls back.
     *
     * THIS IS THE PRIMARY CONCURRENCY CONTROL MECHANISM.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.accountId = :id")
    Optional<Account> findByIdForUpdate(@Param("id") String accountId);

    List<Account> findByCustomer_CustomerId(Long customerId);
}
```

**What `@Lock(LockModeType.PESSIMISTIC_WRITE)` does under the hood**:

Spring Data JPA translates this to:
```sql
SELECT * FROM account WHERE account_id = ? FOR UPDATE
```

This tells PostgreSQL: "Give me this row AND lock it exclusively. Nobody else can modify it or lock it until my transaction ends."

The lock is released when:
- The `@Transactional` method returns normally → `COMMIT` → lock released
- The `@Transactional` method throws a RuntimeException → `ROLLBACK` → lock released

### 6.2 Other Repositories

```java
public interface BankTransactionRepository extends JpaRepository<BankTransaction, String> {

    boolean existsByTransactionId(String transactionId);

    List<BankTransaction> findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(
        String sourceId, String destId);
}

public interface TransactionAuditRepository extends JpaRepository<TransactionAudit, Long> {}

public interface FailedTransactionRepository extends JpaRepository<FailedTransaction, Long> {}

public interface CustomerRepository extends JpaRepository<Customer, Long> {}
```

---

## 7. Exception Hierarchy — Structured Error Handling

```java
/**
 * Base exception for all banking domain errors.
 * Carries an ErrorCategory for structured failure recording.
 */
@Getter
public abstract class BankingException extends RuntimeException {
    private final ErrorCategory category;

    protected BankingException(String message, ErrorCategory category) {
        super(message);
        this.category = category;
    }
}

public class InsufficientBalanceException extends BankingException {
    public InsufficientBalanceException(String accountId, BigDecimal balance, BigDecimal amount) {
        super(String.format("Account %s balance ₹%s insufficient for ₹%s",
              accountId, balance.toPlainString(), amount.toPlainString()),
              ErrorCategory.INSUFFICIENT_FUNDS);
    }
}

public class AccountNotFoundException extends BankingException {
    public AccountNotFoundException(String accountId) {
        super("Account not found: " + accountId, ErrorCategory.ACCOUNT_NOT_FOUND);
    }
}

public class AccountInactiveException extends BankingException {
    public AccountInactiveException(String accountId, AccountStatus status) {
        super(String.format("Account %s is %s", accountId, status),
              ErrorCategory.ACCOUNT_INACTIVE);
    }
}

public class DuplicateTransactionException extends BankingException {
    public DuplicateTransactionException(String transactionId) {
        super("Duplicate transaction ID: " + transactionId,
              ErrorCategory.DUPLICATE_TRANSACTION);
    }
}

public class InvalidTransactionException extends BankingException {
    public InvalidTransactionException(String reason) {
        super(reason, ErrorCategory.INVALID_AMOUNT);
    }
}
```

**Why this hierarchy matters**:
1. The `catch` block in the service can call `ex.getCategory()` to get the structured `ErrorCategory` for the `failed_transaction` table.
2. The `GlobalExceptionHandler` can return different HTTP status codes per exception type.
3. Log messages are descriptive because each exception formats context into its message.

### Global Exception Handler

```java
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(InsufficientBalanceException.class)
    public ResponseEntity<Map<String, Object>> handleInsufficientBalance(
            InsufficientBalanceException ex) {
        log.warn("Transaction rejected: {}", ex.getMessage());
        return ResponseEntity.status(422).body(Map.of(
            "error", ex.getCategory().name(),
            "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(DuplicateTransactionException.class)
    public ResponseEntity<Map<String, Object>> handleDuplicate(
            DuplicateTransactionException ex) {
        log.warn("Duplicate transaction: {}", ex.getMessage());
        return ResponseEntity.status(409).body(Map.of(
            "error", ex.getCategory().name(),
            "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(AccountNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            AccountNotFoundException ex) {
        log.warn("Account not found: {}", ex.getMessage());
        return ResponseEntity.status(404).body(Map.of(
            "error", ex.getCategory().name(),
            "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(BankingException.class)
    public ResponseEntity<Map<String, Object>> handleBankingException(
            BankingException ex) {
        log.error("Banking error: {}", ex.getMessage());
        return ResponseEntity.status(400).body(Map.of(
            "error", ex.getCategory().name(),
            "message", ex.getMessage()
        ));
    }
}
```

---

## 8. Service Layer — The Transaction Engine

This is **the heart of the entire project**. Every design decision — locking, idempotency, ordered lock acquisition, audit trails — converges here.

### 8.1 Complete `BankingService` Design

```java
@Service
@RequiredArgsConstructor
@Slf4j
public class BankingService {

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final AuditService auditService;  // separate service for REQUIRES_NEW

    // ═══════════════════════════════════════════════════════════
    // PUBLIC ENTRY POINT — Called by controller or simulator
    // ═══════════════════════════════════════════════════════════
    @Transactional
    public TransactionResult processTransaction(TransactionRequest request) {
        long startNanos = System.nanoTime();
        String txId = request.transactionId();

        // Add context to every log line from this thread
        MDC.put("txId", txId);
        MDC.put("txType", request.type().name());

        try {
            // ── STEP 1: Input validation ──
            validateRequest(request);

            // ── STEP 2: Idempotency check (Application-level, Tier 1) ──
            if (transactionRepository.existsByTransactionId(txId)) {
                throw new DuplicateTransactionException(txId);
            }

            // ── STEP 3: Route to type-specific handler ──
            TransactionResult result = switch (request.type()) {
                case DEPOSIT    -> processDeposit(request);
                case WITHDRAWAL -> processWithdrawal(request);
                case TRANSFER   -> processTransfer(request);
            };

            // ── STEP 4: Record audit (success) ──
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            auditService.recordAudit(txId, Thread.currentThread().getName(),
                                     durationMs, "SUCCESS");

            log.info("Transaction completed successfully in {}ms", durationMs);
            return new TransactionResult(txId, TransactionStatus.SUCCESS,
                                         "Transaction processed", durationMs);

        } catch (BankingException ex) {
            // ── STEP 5: Record failure in SEPARATE transaction ──
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            auditService.recordFailure(request, ex, durationMs);

            log.warn("Transaction failed: {} ({}ms)", ex.getMessage(), durationMs);
            throw ex;  // RE-THROW so @Transactional rolls back balance changes

        } finally {
            MDC.clear();  // Always clean up MDC
        }
    }

    // ═══════════════════════════════════════════════════════════
    // DEPOSIT — Credit money into an account
    // ═══════════════════════════════════════════════════════════
    private TransactionResult processDeposit(TransactionRequest request) {
        String destId = request.destinationAccountId();

        // Lock the account row (prevents concurrent modification)
        Account account = accountRepository.findByIdForUpdate(destId)
                .orElseThrow(() -> new AccountNotFoundException(destId));

        validateAccountActive(account);

        // Credit the balance
        account.setBalance(account.getBalance().add(request.amount()));
        accountRepository.save(account);

        // Record the transaction in the ledger
        saveLedgerEntry(request, TransactionStatus.SUCCESS);

        log.info("DEPOSIT: {} credited ₹{} → new balance ₹{}",
                 destId, request.amount(), account.getBalance());

        return new TransactionResult(request.transactionId(),
                TransactionStatus.SUCCESS, "Deposit successful", 0);
    }

    // ═══════════════════════════════════════════════════════════
    // WITHDRAWAL — Debit money from an account
    // ═══════════════════════════════════════════════════════════
    private TransactionResult processWithdrawal(TransactionRequest request) {
        String srcId = request.sourceAccountId();

        Account account = accountRepository.findByIdForUpdate(srcId)
                .orElseThrow(() -> new AccountNotFoundException(srcId));

        validateAccountActive(account);
        validateSufficientBalance(account, request.amount());

        // Debit the balance
        account.setBalance(account.getBalance().subtract(request.amount()));
        accountRepository.save(account);

        saveLedgerEntry(request, TransactionStatus.SUCCESS);

        log.info("WITHDRAWAL: {} debited ₹{} → new balance ₹{}",
                 srcId, request.amount(), account.getBalance());

        return new TransactionResult(request.transactionId(),
                TransactionStatus.SUCCESS, "Withdrawal successful", 0);
    }

    // ═══════════════════════════════════════════════════════════
    // TRANSFER — The most complex operation (TWO account locks)
    // ═══════════════════════════════════════════════════════════
    private TransactionResult processTransfer(TransactionRequest request) {
        String srcId  = request.sourceAccountId();
        String destId = request.destinationAccountId();

        // Self-transfer guard
        if (srcId.equals(destId)) {
            throw new InvalidTransactionException("Cannot transfer to the same account");
        }

        // ════════════════════════════════════════════════════════
        // CRITICAL: ORDERED LOCK ACQUISITION — prevents deadlocks
        // Always lock the account with the SMALLER ID first.
        //
        // Without this: Thread1 locks A, waits for B
        //               Thread2 locks B, waits for A → DEADLOCK
        //
        // With this:    Both threads try to lock A first (smaller ID)
        //               One waits, the other proceeds → NO DEADLOCK
        // ════════════════════════════════════════════════════════
        String firstId  = srcId.compareTo(destId) < 0 ? srcId  : destId;
        String secondId = srcId.compareTo(destId) < 0 ? destId : srcId;

        Account first = accountRepository.findByIdForUpdate(firstId)
                .orElseThrow(() -> new AccountNotFoundException(firstId));
        Account second = accountRepository.findByIdForUpdate(secondId)
                .orElseThrow(() -> new AccountNotFoundException(secondId));

        // Map back to source/destination regardless of lock order
        Account source = firstId.equals(srcId) ? first : second;
        Account dest   = firstId.equals(srcId) ? second : first;

        // Validate both accounts
        validateAccountActive(source);
        validateAccountActive(dest);
        validateSufficientBalance(source, request.amount());

        // Execute the transfer
        source.setBalance(source.getBalance().subtract(request.amount()));
        dest.setBalance(dest.getBalance().add(request.amount()));

        accountRepository.save(source);
        accountRepository.save(dest);

        saveLedgerEntry(request, TransactionStatus.SUCCESS);

        log.info("TRANSFER: {} → {} amount ₹{} | src balance ₹{} | dest balance ₹{}",
                 srcId, destId, request.amount(),
                 source.getBalance(), dest.getBalance());

        return new TransactionResult(request.transactionId(),
                TransactionStatus.SUCCESS, "Transfer successful", 0);
    }

    // ═══════════════════════════════════════════════════════════
    // VALIDATION HELPERS
    // ═══════════════════════════════════════════════════════════
    private void validateRequest(TransactionRequest request) {
        if (request.transactionId() == null || request.transactionId().isBlank()) {
            throw new InvalidTransactionException("Transaction ID is required");
        }
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionException("Amount must be positive");
        }
        switch (request.type()) {
            case DEPOSIT -> {
                if (request.destinationAccountId() == null)
                    throw new InvalidTransactionException(
                        "Destination account required for DEPOSIT");
            }
            case WITHDRAWAL -> {
                if (request.sourceAccountId() == null)
                    throw new InvalidTransactionException(
                        "Source account required for WITHDRAWAL");
            }
            case TRANSFER -> {
                if (request.sourceAccountId() == null || request.destinationAccountId() == null)
                    throw new InvalidTransactionException(
                        "Both source and destination required for TRANSFER");
            }
        }
    }

    private void validateAccountActive(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException(
                account.getAccountId(), account.getStatus());
        }
    }

    private void validateSufficientBalance(Account account, BigDecimal amount) {
        // compareTo: returns negative if balance < amount
        if (account.getBalance().compareTo(amount) < 0) {
            throw new InsufficientBalanceException(
                account.getAccountId(), account.getBalance(), amount);
        }
    }

    private void saveLedgerEntry(TransactionRequest request, TransactionStatus status) {
        BankTransaction txn = new BankTransaction(
            request.transactionId(), request.type(),
            request.sourceAccountId(), request.destinationAccountId(),
            request.amount(), status,
            request.channel() != null ? request.channel() : "SYSTEM"
        );
        transactionRepository.save(txn);
    }
}
```

---

## 9. Concurrency Deep-Dive

### 9.1 Why `@Transactional` Matters

When you annotate `processTransaction()` with `@Transactional`:

1. Spring creates a **proxy** around your `BankingService` bean.
2. When `processTransaction` is called, the proxy:
   - Obtains a database connection from HikariCP
   - Calls `BEGIN` (starts a database transaction)
   - Calls your actual method
   - If the method returns normally → calls `COMMIT`
   - If the method throws a RuntimeException → calls `ROLLBACK`
   - Returns the connection to the pool

**The critical gotcha**: `@Transactional` only works when the method is called **from outside the class** (through the Spring proxy). If `processTransfer()` were public and `@Transactional`, but called from `processTransaction()` within the same class, the annotation would be **silently ignored**. That's why we keep one `@Transactional` entry point and make the helper methods private.

### 9.2 The `AuditService` — Why `REQUIRES_NEW` Is Essential

```java
@Service
@RequiredArgsConstructor
@Slf4j
public class AuditService {

    private final BankTransactionRepository transactionRepository;
    private final TransactionAuditRepository auditRepository;
    private final FailedTransactionRepository failedTxnRepository;

    /**
     * Saves audit record in a SEPARATE database transaction.
     * This survives even if the calling transaction rolls back.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAudit(String txId, String threadName,
                            long durationMs, String status) {
        TransactionAudit audit = TransactionAudit.builder()
                .transactionId(txId)
                .threadName(threadName)
                .durationMs(durationMs)
                .executionStatus(status)
                .build();
        auditRepository.save(audit);
    }

    /**
     * Records both the failed transaction AND the failure details.
     * Uses REQUIRES_NEW so these records persist even when the
     * main transaction rolls back.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(TransactionRequest request,
                              BankingException ex, long durationMs) {
        // Save the transaction record with FAILED status
        BankTransaction txn = new BankTransaction(
            request.transactionId(), request.type(),
            request.sourceAccountId(), request.destinationAccountId(),
            request.amount(), TransactionStatus.FAILED,
            request.channel() != null ? request.channel() : "SYSTEM"
        );
        transactionRepository.save(txn);

        // Save the failure details
        FailedTransaction failure = FailedTransaction.builder()
                .transactionId(request.transactionId())
                .errorCategory(ex.getCategory())
                .failureReason(ex.getMessage())
                .build();
        failedTxnRepository.save(failure);

        // Also save audit
        recordAudit(request.transactionId(),
                    Thread.currentThread().getName(), durationMs, "FAILED");
    }
}
```

**Why this MUST be in a separate class**:

The `Propagation.REQUIRES_NEW` annotation tells Spring: "Suspend the current transaction, open a brand-new one, do this work, commit the new one, then resume the original." But this only works through the Spring proxy — which requires a **cross-class method call**. If `recordFailure` were in `BankingService` itself, the `REQUIRES_NEW` would be silently ignored, and the failure records would be rolled back along with the main transaction.

**The flow when a transaction fails**:
```
BankingService.processTransaction()
  │
  ├─ @Transactional(REQUIRED) ← Transaction T1 starts
  │   ├─ Lock account
  │   ├─ Check balance → INSUFFICIENT
  │   ├─ catch (BankingException)
  │   │   └─ auditService.recordFailure(...)
  │   │       ├─ @Transactional(REQUIRES_NEW) ← T1 SUSPENDED, T2 starts
  │   │       ├─ INSERT into bank_transaction (status=FAILED)
  │   │       ├─ INSERT into failed_transaction
  │   │       ├─ INSERT into transaction_audit
  │   │       └─ T2 COMMITS ← failure records are PERMANENT
  │   │
  │   ├─ throw ex  ← re-thrown to trigger T1 rollback
  │   └─ T1 ROLLBACK ← balance changes undone, but failure records survive
```

### 9.3 Two-Tier Idempotency

**Tier 1 — Application Check**:
```java
if (transactionRepository.existsByTransactionId(txId)) {
    throw new DuplicateTransactionException(txId);
}
```
This catches 99% of duplicate submissions. But there's a **tiny race window**: two threads could both call `existsByTransactionId`, both get `false`, and both proceed to INSERT.

**Tier 2 — Database PRIMARY KEY**:
When the second thread tries to INSERT a row with the same `transaction_id`, the database throws a `DataIntegrityViolationException` (unique constraint violation). Spring's `@Transactional` catches this and rolls back the entire transaction.

You should handle this in your exception handler:
```java
@ExceptionHandler(DataIntegrityViolationException.class)
public ResponseEntity<Map<String, Object>> handleDuplicateKey(
        DataIntegrityViolationException ex) {
    if (ex.getMessage() != null && ex.getMessage().contains("bank_transaction_pkey")) {
        log.warn("Database-level duplicate rejection: {}", ex.getMessage());
        return ResponseEntity.status(409).body(Map.of(
            "error", "DUPLICATE_TRANSACTION",
            "message", "Transaction already processed (DB constraint)"
        ));
    }
    throw ex;  // re-throw if it's a different constraint violation
}
```

---

## 10. Thread Pool Configuration

```java
@Configuration
public class ThreadPoolConfig {

    @Bean(name = "transactionExecutor")
    public ExecutorService transactionExecutor(
            @Value("${banking.thread-pool.core-size:10}") int coreSize,
            @Value("${banking.thread-pool.max-size:10}") int maxSize,
            @Value("${banking.thread-pool.queue-capacity:5000}") int queueCapacity) {

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
            coreSize,
            maxSize,
            60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(queueCapacity),
            new CustomThreadFactory("txn-worker-"),
            new ThreadPoolExecutor.CallerRunsPolicy()
        );

        // Allow core threads to time out when idle
        executor.allowCoreThreadTimeOut(true);

        return executor;
    }
}
```

### Custom Thread Factory (meaningful thread names)

```java
public class CustomThreadFactory implements ThreadFactory {
    private final AtomicInteger counter = new AtomicInteger(1);
    private final String prefix;

    public CustomThreadFactory(String prefix) {
        this.prefix = prefix;
    }

    @Override
    public Thread newThread(Runnable r) {
        Thread t = new Thread(r, prefix + counter.getAndIncrement());
        t.setDaemon(false);  // non-daemon so JVM waits for them
        return t;
    }
}
```

### Understanding Thread Pool Parameters

| Parameter | Value | What It Does |
|:---|:---|:---|
| `corePoolSize` | 10 | The pool always keeps at least 10 threads alive (unless `allowCoreThreadTimeOut` is true). |
| `maximumPoolSize` | 10 | Same as core (fixed-size pool). The pool will never create more than 10 threads. |
| `keepAliveTime` | 60 seconds | Idle threads beyond the core count are terminated after 60s. |
| `workQueue` | `ArrayBlockingQueue(5000)` | A **bounded** queue holding up to 5,000 waiting tasks. |
| `rejectedExecutionHandler` | `CallerRunsPolicy` | When the queue is full AND all threads are busy, the **submitting thread runs the task itself**. This is natural backpressure. |

**Why `CallerRunsPolicy` and not `AbortPolicy`?**

| Policy | What Happens When Queue Is Full | Consequence |
|:---|:---|:---|
| `AbortPolicy` (default) | Throws `RejectedExecutionException` | Transactions are dropped. Data loss. |
| `DiscardPolicy` | Silently drops the task | Transactions vanish without a trace. Worse than AbortPolicy. |
| `DiscardOldestPolicy` | Drops the oldest queued task | Drops a transaction that was submitted first. FIFO violation. |
| `CallerRunsPolicy` ✓ | The submitting thread runs the task | Natural backpressure — the producer slows down. No data loss. |

**Why bounded queue and not unbounded?**  
`new LinkedBlockingQueue<>()` (unbounded) will accept tasks forever. If your 10 threads can't keep up, the queue grows to millions of tasks, consuming gigabytes of memory, and eventually triggers `OutOfMemoryError`. A bounded queue with `CallerRunsPolicy` ensures the system degrades gracefully under load.

---

## 11. Logging Architecture

### 11.1 Two Separate Logging Systems

| System | Technology | Destination | Purpose | Who Reads It |
|:---|:---|:---|:---|:---|
| **Operational Logs** | SLF4J + Logback + MDC | Console + `logs/banking.log` | Debugging, monitoring, incident response | Developers, SREs |
| **Business Audit** | Database tables | `transaction_audit`, `failed_transaction` | Regulatory compliance, analytics | Auditors, analysts |

### 11.2 MDC (Mapped Diagnostic Context)

MDC tags every log line from a thread with contextual data:

```java
// At start of processing
MDC.put("txId", request.transactionId());
MDC.put("txType", request.type().name());

// Log lines automatically include the context:
// 2026-11-25T18:30:00 [txn-worker-3] [txId=550e8400-...] [type=TRANSFER] INFO  - Processing...

// At end (in finally block)
MDC.clear();
```

### 11.3 Logback Configuration

**File**: `src/main/resources/logback-spring.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <!-- Console output with MDC context -->
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>
                %d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] [txId=%X{txId}] [%X{txType}] %-5level %logger{36} - %msg%n
            </pattern>
        </encoder>
    </appender>

    <!-- Rolling file for persistent logs -->
    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>logs/banking.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
            <fileNamePattern>logs/banking.%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <maxFileSize>10MB</maxFileSize>
            <maxHistory>30</maxHistory>
            <totalSizeCap>500MB</totalSizeCap>
        </rollingPolicy>
        <encoder>
            <pattern>
                %d{ISO8601} [%thread] [txId=%X{txId}] [%X{txType}] %-5level %logger{36} - %msg%n
            </pattern>
        </encoder>
    </appender>

    <!-- Suppress noisy Hibernate SQL logs (turn on for debugging) -->
    <logger name="org.hibernate.SQL" level="WARN" />
    <logger name="org.hibernate.type.descriptor.sql" level="WARN" />

    <root level="INFO">
        <appender-ref ref="CONSOLE" />
        <appender-ref ref="FILE" />
    </root>
</configuration>
```

### 11.4 What Good Log Output Looks Like

```
2026-11-25 18:30:00.123 [txn-worker-3] [txId=550e8400-e29b] [TRANSFER] INFO  BankingService - Processing transaction
2026-11-25 18:30:00.125 [txn-worker-3] [txId=550e8400-e29b] [TRANSFER] INFO  BankingService - TRANSFER: ACC-00012 → ACC-00045 amount ₹5000.00 | src balance ₹45000.00 | dest balance ₹55000.00
2026-11-25 18:30:00.128 [txn-worker-3] [txId=550e8400-e29b] [TRANSFER] INFO  BankingService - Transaction completed successfully in 5ms
2026-11-25 18:30:00.130 [txn-worker-7] [txId=a1b2c3d4-5678] [WITHDRAWAL] WARN  BankingService - Transaction failed: Account ACC-00042 balance ₹3000.00 insufficient for ₹7000.00 (2ms)
```

Notice how every line includes `[txn-worker-N]` (which thread) and `[txId=...]` (which transaction). When you're debugging a concurrency issue in production, you can grep by `txId` to follow one transaction across all log lines, or grep by thread name to see what one worker was doing.

---

## 12. Testing Strategy

### 12.1 Test Categories

| Category | Framework | What It Tests | Database |
|:---|:---|:---|:---|
| **Unit Tests** | JUnit 5 + Mockito | Validation logic, helper methods, exception construction | Mocked |
| **Integration Tests** | Spring Boot Test + Testcontainers | Full request lifecycle through all layers | Real PostgreSQL in Docker |
| **Concurrency Tests** | JUnit 5 + CountDownLatch + ExecutorService | Race conditions, deadlocks, idempotency under parallel execution | Real PostgreSQL |

### 12.2 Testcontainers Setup

```java
@SpringBootTest
@Testcontainers
abstract class BaseIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("test_banking_db")
            .withUsername("test_user")
            .withPassword("test_pass")
            .withInitScript("schema.sql");  // runs your DDL automatically

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",      postgres::getJdbcUrl);
        registry.add("spring.datasource.username",  postgres::getUsername);
        registry.add("spring.datasource.password",  postgres::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }
}
```

**Why Testcontainers?**  
Your test uses a real PostgreSQL — not H2, not an in-memory fake. This means your `CHECK` constraints, `SELECT ... FOR UPDATE` locking, and PostgreSQL-specific behavior all work exactly as they do in production. When the evaluator runs `mvn test`, Docker spins up a temporary PostgreSQL, runs all tests, and tears it down. Zero manual setup.

### 12.3 The Mandatory Concurrency Test

```java
class ConcurrentWithdrawalTest extends BaseIntegrationTest {

    @Autowired private BankingService bankingService;
    @Autowired private AccountRepository accountRepository;

    @BeforeEach
    void seedTestAccount() {
        // Create account with ₹10,000 balance
        // (seed via repository or SQL script)
    }

    @Test
    @DisplayName("Two concurrent withdrawals (₹7000 + ₹5000) on ₹10000 account: only one succeeds")
    void testConcurrentWithdrawals_OnlyOneSucceeds() throws Exception {
        String accountId = "ACC-TEST-001";

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);  // synchronizes start

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures  = new AtomicInteger(0);

        // Thread 1: Withdraw ₹7,000
        Future<?> f1 = executor.submit(() -> {
            try {
                startGate.await();  // wait for the signal
                bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                    accountId, null, new BigDecimal("7000"), "TEST"));
                successes.incrementAndGet();
            } catch (Exception e) {
                failures.incrementAndGet();
            }
        });

        // Thread 2: Withdraw ₹5,000
        Future<?> f2 = executor.submit(() -> {
            try {
                startGate.await();
                bankingService.processTransaction(new TransactionRequest(
                    UUID.randomUUID().toString(), TransactionType.WITHDRAWAL,
                    accountId, null, new BigDecimal("5000"), "TEST"));
                successes.incrementAndGet();
            } catch (Exception e) {
                failures.incrementAndGet();
            }
        });

        // FIRE — both threads start simultaneously
        startGate.countDown();

        f1.get(10, TimeUnit.SECONDS);
        f2.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        // ═══ ASSERTIONS ═══
        assertThat(successes.get()).isEqualTo(1);  // exactly one succeeds
        assertThat(failures.get()).isEqualTo(1);   // exactly one fails

        Account account = accountRepository.findById(accountId).orElseThrow();
        assertThat(account.getBalance())
            .isGreaterThanOrEqualTo(BigDecimal.ZERO);  // NEVER negative
        assertThat(account.getBalance())
            .isIn(new BigDecimal("3000.00"),    // if ₹7000 went first
                  new BigDecimal("5000.00"));   // if ₹5000 went first
    }
}
```

**Why `CountDownLatch`?**  
Without it, Thread 1 might finish before Thread 2 even starts — making it a sequential test, not a concurrent one. The latch forces both threads to reach the starting line, then releases them simultaneously, maximizing the chance of a real race condition.

### 12.4 Deadlock Prevention Test

```java
@Test
@DisplayName("Opposite-direction transfers (A→B and B→A) must not deadlock")
void testOppositeDirectionTransfers_NoDeadlock() throws Exception {
    // Setup: Account A and B each with ₹50,000
    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch startGate = new CountDownLatch(1);

    Future<?> f1 = executor.submit(() -> {
        try { startGate.await(); } catch (InterruptedException e) { return; }
        bankingService.processTransaction(new TransactionRequest(
            UUID.randomUUID().toString(), TransactionType.TRANSFER,
            "ACC-A", "ACC-B", new BigDecimal("1000"), "TEST"));
    });

    Future<?> f2 = executor.submit(() -> {
        try { startGate.await(); } catch (InterruptedException e) { return; }
        bankingService.processTransaction(new TransactionRequest(
            UUID.randomUUID().toString(), TransactionType.TRANSFER,
            "ACC-B", "ACC-A", new BigDecimal("1000"), "TEST"));
    });

    startGate.countDown();

    // If this line takes >10 seconds, we have a deadlock
    f1.get(10, TimeUnit.SECONDS);
    f2.get(10, TimeUnit.SECONDS);

    executor.shutdown();

    // Both succeed; total balance is conserved
    Account a = accountRepository.findById("ACC-A").orElseThrow();
    Account b = accountRepository.findById("ACC-B").orElseThrow();
    assertThat(a.getBalance().add(b.getBalance()))
        .isEqualByComparingTo(new BigDecimal("100000.00"));
}
```

### 12.5 Idempotency Test

```java
@Test
@DisplayName("Duplicate transaction ID must be rejected — no double-credit")
void testDuplicateTransactionId_SecondAttemptRejected() {
    String sharedTxId = "TXN-IDEM-001";
    String accountId = "ACC-TEST-002"; // seeded with ₹10,000

    // First attempt — should succeed
    bankingService.processTransaction(new TransactionRequest(
        sharedTxId, TransactionType.DEPOSIT, null, accountId,
        new BigDecimal("1000"), "TEST"));

    // Second attempt with SAME transaction ID — must be rejected
    assertThatThrownBy(() ->
        bankingService.processTransaction(new TransactionRequest(
            sharedTxId, TransactionType.DEPOSIT, null, accountId,
            new BigDecimal("1000"), "TEST"))
    ).isInstanceOf(DuplicateTransactionException.class);

    // Balance should reflect only ONE deposit
    Account account = accountRepository.findById(accountId).orElseThrow();
    assertThat(account.getBalance())
        .isEqualByComparingTo(new BigDecimal("11000.00"));
}
```

### 12.6 Additional Tests Checklist

| Test | What It Proves |
|:---|:---|
| Deposit to inactive account → `AccountInactiveException` | Account status validation works |
| Withdrawal exceeding balance → `InsufficientBalanceException` | Balance check works |
| Transfer to nonexistent account → `AccountNotFoundException` | FK-level validation works |
| Zero/negative amount → `InvalidTransactionException` | Input validation works |
| Self-transfer (same src and dest) → `InvalidTransactionException` | Guard logic works |
| Happy-path deposit → balance increases correctly | Basic functionality works |
| Happy-path withdrawal → balance decreases correctly | Basic functionality works |
| Happy-path transfer → source decreases, dest increases by same amount | Conservation of money |

---

## 13. 50K Load Simulator & Benchmark Harness

### 13.1 Transaction Generator

```java
@Component
@RequiredArgsConstructor
public class TransactionGenerator {

    private final AccountRepository accountRepository;
    private final Random random = new Random(42);  // fixed seed = reproducible

    public List<TransactionRequest> generate(int count) {
        List<String> accountIds = accountRepository.findAll().stream()
            .filter(a -> a.getStatus() == AccountStatus.ACTIVE)
            .map(Account::getAccountId)
            .toList();

        List<TransactionRequest> transactions = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            TransactionType type = pickWeightedType();
            String txId = UUID.randomUUID().toString();
            BigDecimal amount = randomAmount(100, 5000);
            String src = null, dest = null;

            switch (type) {
                case DEPOSIT    -> dest = pickRandom(accountIds);
                case WITHDRAWAL -> src  = pickRandom(accountIds);
                case TRANSFER   -> {
                    src  = pickRandom(accountIds);
                    dest = pickRandomExcluding(accountIds, src);
                }
            }
            transactions.add(new TransactionRequest(
                txId, type, src, dest, amount, "BENCHMARK"));
        }

        // Inject edge cases: ~2% duplicate IDs, ~2% invalid accounts
        injectDuplicateIds(transactions, (int)(count * 0.02));
        injectInvalidAccounts(transactions, (int)(count * 0.02));

        Collections.shuffle(transactions, random);
        return transactions;
    }

    private TransactionType pickWeightedType() {
        int roll = random.nextInt(100);
        if (roll < 50)  return TransactionType.TRANSFER;    // 50%
        if (roll < 80)  return TransactionType.WITHDRAWAL;  // 30%
        return TransactionType.DEPOSIT;                     // 20%
    }

    private BigDecimal randomAmount(int min, int max) {
        int amount = min + random.nextInt(max - min + 1);
        return new BigDecimal(amount).setScale(2, RoundingMode.HALF_UP);
    }

    private String pickRandom(List<String> ids) {
        return ids.get(random.nextInt(ids.size()));
    }

    private String pickRandomExcluding(List<String> ids, String exclude) {
        String picked;
        do { picked = pickRandom(ids); } while (picked.equals(exclude));
        return picked;
    }
}
```

### 13.2 Benchmark Runner

```java
@Component
@RequiredArgsConstructor
@Slf4j
public class BenchmarkRunner {

    private final BankingService bankingService;
    private final TransactionGenerator generator;

    public record BenchmarkResult(
        int threadCount, int totalTransactions,
        int successes, int failures,
        long elapsedMs, double tps
    ) {}

    public BenchmarkResult runBenchmark(
            List<TransactionRequest> transactions, int threadCount) {

        ExecutorService executor = Executors.newFixedThreadPool(threadCount,
            new CustomThreadFactory("bench-worker-"));

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures  = new AtomicInteger(0);

        long startNanos = System.nanoTime();

        List<Future<?>> futures = transactions.stream()
            .map(tx -> executor.submit(() -> {
                try {
                    bankingService.processTransaction(tx);
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
            }))
            .toList();

        // Wait for all tasks to complete
        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ignored) {}
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        double tps = (double) transactions.size() / (elapsedMs / 1000.0);

        executor.shutdown();

        return new BenchmarkResult(threadCount, transactions.size(),
            successes.get(), failures.get(), elapsedMs, tps);
    }

    /**
     * Run the full benchmark suite: 1, 5, 10, 20 threads.
     */
    public void runFullBenchmarkSuite() {
        int[] threadCounts = {1, 5, 10, 20};

        log.info("╔══════════════════════════════════════════════════════╗");
        log.info("║       BANKING TRANSACTION BENCHMARK SUITE           ║");
        log.info("╚══════════════════════════════════════════════════════╝");

        for (int tc : threadCounts) {
            // Reset DB state before each run for fair comparison
            // (implement resetDatabase() to truncate tables and re-seed)

            List<TransactionRequest> transactions = generator.generate(50_000);

            log.info("Starting benchmark: {} threads, {} transactions...",
                     tc, transactions.size());

            BenchmarkResult result = runBenchmark(transactions, tc);

            log.info("┌─── Benchmark Result: {} Threads ───┐", result.threadCount());
            log.info("│ Total Transactions : {}",    result.totalTransactions());
            log.info("│ Successes          : {}",    result.successes());
            log.info("│ Failures           : {}",    result.failures());
            log.info("│ Elapsed Time       : {} ms", result.elapsedMs());
            log.info("│ Throughput (TPS)    : {:.2f}", result.tps());
            log.info("└────────────────────────────────────┘");
        }
    }
}
```

### 13.3 Expected Results & Analysis

| Threads | Expected TPS | Observation |
|:---:|:---:|:---|
| 1 | ~500–1,000 | Baseline. Single-threaded, limited by DB round-trip latency. |
| 5 | ~2,000–3,500 | Big jump. Threads overlap I/O waits. |
| 10 | ~3,000–5,000 | Still improving but gains diminish. |
| 20 | ~3,500–5,500 | Marginal gain or slight regression due to contention. |

**What to write in your analysis (this is what impresses the evaluator)**:

1. **1 → 5 threads**: Throughput jumps because transactions are I/O-bound. While Thread 1 waits for the database to respond, Threads 2–5 submit their own queries. Classic concurrency benefit for I/O-bound workloads.

2. **10 → 20 threads, diminishing returns**: Three factors converge:
   - **HikariCP pool saturation**: With `maximum-pool-size=20`, 20 threads each hold a connection. More threads would queue for connections.
   - **Row-level lock contention**: Popular accounts become hot spots. Thread A locks Account X; Threads B, C, D all queue waiting for X.
   - **Amdahl's Law**: If 10% of work is inherently serial (generating responses, logging), the maximum theoretical speedup is 10×, regardless of how many threads you add.
   - **Context switching**: The OS spends time switching between 20+ threads — pure overhead.

3. **Suggested experiment**: Run 20 threads with `maximum-pool-size: 5` and observe the drastic throughput drop. This demonstrates the coupling between thread count and connection pool size.

---

## 14. Application Configuration

**File**: `src/main/resources/application.yml`

```yaml
spring:
  application:
    name: banking-transaction-system

  # ── Database ──
  datasource:
    url: jdbc:postgresql://localhost:5432/banking_db
    username: banking_app
    password: banking_secret_2026
    hikari:
      maximum-pool-size: 20
      minimum-idle: 5
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000
      leak-detection-threshold: 60000

  # ── JPA / Hibernate ──
  jpa:
    hibernate:
      ddl-auto: validate     # NEVER use 'create' or 'update' — manage schema via schema.sql
    show-sql: false           # Turn on temporarily for debugging
    properties:
      hibernate:
        dialect: org.hibernate.dialect.PostgreSQLDialect
        format_sql: true
        jdbc:
          batch_size: 50      # Batch inserts for audit records
        order_inserts: true
        order_updates: true

  # ── Schema initialization ──
  sql:
    init:
      mode: always
      schema-locations: classpath:schema.sql
      data-locations: classpath:data.sql

# ── Custom application properties ──
banking:
  thread-pool:
    core-size: 10
    max-size: 10
    queue-capacity: 5000

# ── Logging ──
logging:
  level:
    com.banking: INFO
    org.hibernate.SQL: WARN
  file:
    name: logs/banking.log
```

---

## 15. Common Mistakes & Anti-Patterns

| # | Mistake | Why It's Dangerous | Correct Approach |
|:---|:---|:---|:---|
| 1 | Using `double` or `float` for money | `0.1 + 0.2 = 0.30000000000000004`. Over 50k transactions, your books won't reconcile. | **Always `BigDecimal`.** Compare with `compareTo()`, never `equals()`. |
| 2 | Calling `@Transactional` method from within the same class | Spring's proxy is bypassed. The method runs WITHOUT a transaction. Balance updates may partially commit. | Put `@Transactional` methods in a separate `@Service` bean. |
| 3 | Swallowing exceptions in the `catch` block (not re-throwing) | `@Transactional` sees a normal return → `COMMIT` → half-done balance changes are persisted. | **Always re-throw** after recording the failure. |
| 4 | Recording failure records inside the main `@Transactional` | When the main transaction rolls back, the failure records are rolled back too. You have no audit trail for failed transactions. | Use `Propagation.REQUIRES_NEW` in a separate `AuditService`. |
| 5 | Not ordering lock acquisition in transfers | Two concurrent opposite-direction transfers deadlock. `A→B` locks A, `B→A` locks B, both wait forever. | **Always lock the smaller account ID first.** |
| 6 | Using `@GeneratedValue` on `transactionId` | Every retry creates a new row. Duplicate debits on network retries. No idempotency. | Client-supplied UUID as the `@Id`. |
| 7 | Using unbounded `LinkedBlockingQueue` for thread pool | Queue grows to millions of tasks → `OutOfMemoryError`. | **Bounded `ArrayBlockingQueue`** + `CallerRunsPolicy`. |
| 8 | Using `BigDecimal.equals()` for comparison | `new BigDecimal("1.0").equals(new BigDecimal("1.00"))` returns `false` (different scale). | Use `compareTo() == 0` or `isEqualByComparingTo()` in assertions. |
| 9 | Forgetting `MDC.clear()` in a `finally` block | Thread pool reuses threads. The next task on this thread inherits stale MDC context from the previous task. Wrong transaction IDs in logs. | **Always clear MDC in `finally`.** |
| 10 | Using `ddl-auto: create` or `update` | Hibernate generates an imprecise schema. Loses `CHECK` constraints, partial indexes, triggers, `COMMENT ON` statements. | Use `ddl-auto: validate` and manage schema via `schema.sql`. |
| 11 | Using `System.out.println` for logging | No timestamps, no thread names, no log levels, no file rotation, not configurable. | **SLF4J + Logback + MDC everywhere.** |
| 12 | Not testing with `CountDownLatch` for concurrency tests | Thread 1 may finish before Thread 2 starts. It's a sequential test disguised as a concurrent one. | Use `CountDownLatch` to synchronize thread start. |

---

## Appendix: Complete Transaction Lifecycle Diagram

```mermaid
sequenceDiagram
    autonumber
    actor Client as Client / Load Simulator
    participant TP as ThreadPool
    participant Svc as BankingService
    participant Audit as AuditService
    participant Repo as Repositories
    participant DB as PostgreSQL

    Client->>TP: submit(transactionRequest)
    TP->>Svc: processTransaction(request)
    
    Note over Svc: MDC.put(txId, type)
    Svc->>Svc: validateRequest()
    Svc->>Repo: existsByTransactionId(txId)
    Repo->>DB: SELECT EXISTS(...)
    DB-->>Repo: false
    
    Note over Svc,DB: @Transactional BEGIN
    
    alt TRANSFER
        Note over Svc: Determine lock order: min(src,dest) first
        Svc->>DB: SELECT ... FOR UPDATE (smaller ID)
        DB-->>Svc: Row locked
        Svc->>DB: SELECT ... FOR UPDATE (larger ID)
        DB-->>Svc: Row locked
    else DEPOSIT or WITHDRAWAL
        Svc->>DB: SELECT ... FOR UPDATE (target account)
        DB-->>Svc: Row locked
    end
    
    Svc->>Svc: validateAccountActive()
    Svc->>Svc: validateSufficientBalance()
    
    alt Validation PASSES
        Svc->>DB: UPDATE account SET balance = ...
        Svc->>DB: INSERT INTO bank_transaction (SUCCESS)
        Note over Svc,DB: @Transactional COMMIT
        Svc->>Audit: recordAudit(txId, thread, duration, SUCCESS)
        Note over Audit,DB: REQUIRES_NEW — separate txn
        Audit->>DB: INSERT INTO transaction_audit
        Note over Audit,DB: COMMIT (audit txn)
        Svc-->>Client: TransactionResult(SUCCESS)
    else Validation FAILS
        Svc->>Audit: recordFailure(request, exception, duration)
        Note over Audit,DB: REQUIRES_NEW — separate txn
        Audit->>DB: INSERT INTO bank_transaction (FAILED)
        Audit->>DB: INSERT INTO failed_transaction
        Audit->>DB: INSERT INTO transaction_audit
        Note over Audit,DB: COMMIT (failure records persist)
        Svc->>Svc: throw BankingException
        Note over Svc,DB: @Transactional ROLLBACK (balance unchanged)
        Svc-->>Client: Error Response
    end
    
    Note over Svc: MDC.clear()
```
