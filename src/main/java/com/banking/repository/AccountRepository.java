package com.banking.repository;

import com.banking.dto.AccountSummary;
import com.banking.entity.Account;
import com.banking.enums.AccountStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, String> {

    /**
     * Acquires an EXCLUSIVE ROW LOCK via SELECT ... FOR UPDATE.
     * Any concurrent transaction attempting to lock the same row will BLOCK
     * until this transaction commits or rolls back.
     * THIS IS THE PRIMARY CONCURRENCY CONTROL MECHANISM.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.accountId = :id")
    Optional<Account> findByIdForUpdate(@Param("id") String accountId);

    List<Account> findByCustomer_CustomerId(Long customerId);

    @Query("SELECT a FROM Account a JOIN FETCH a.customer WHERE a.customer.customerId = :customerId ORDER BY a.accountId ASC")
    List<Account> findByCustomerIdWithCustomer(@Param("customerId") Long customerId);

    @Query("SELECT a FROM Account a JOIN FETCH a.customer ORDER BY a.accountId ASC")
    List<Account> findAllWithCustomer();

    @Query("SELECT a FROM Account a JOIN FETCH a.customer WHERE a.accountId = :id")
    Optional<Account> findByIdWithCustomer(@Param("id") String accountId);

    @Query("SELECT COALESCE(SUM(a.balance), 0) FROM Account a")
    BigDecimal sumTotalBalance();

    long countByStatus(AccountStatus status);

    // Paginated search across all accounts (uses constructor projection so SQL LIMIT/OFFSET applies)
    @Query("""
            SELECT new com.banking.dto.AccountSummary(
                a.accountId, c.customerId, c.fullName, a.balance, a.currency, a.status, a.updatedAt
            )
            FROM Account a
            JOIN a.customer c
            WHERE LOWER(a.accountId) LIKE :pattern OR LOWER(c.fullName) LIKE :pattern
            ORDER BY a.accountId ASC
            """)
    Page<AccountSummary> searchAll(@Param("pattern") String pattern, Pageable pageable);

    @Query("""
            SELECT new com.banking.dto.AccountSummary(
                a.accountId, c.customerId, c.fullName, a.balance, a.currency, a.status, a.updatedAt
            )
            FROM Account a
            JOIN a.customer c
            WHERE a.status = :status
              AND (LOWER(a.accountId) LIKE :pattern OR LOWER(c.fullName) LIKE :pattern)
            ORDER BY a.accountId ASC
            """)
    Page<AccountSummary> searchAllByStatus(
            @Param("status") AccountStatus status,
            @Param("pattern") String pattern,
            Pageable pageable);

    @Query("""
            SELECT new com.banking.dto.AccountSummary(
                a.accountId, c.customerId, c.fullName, a.balance, a.currency, a.status, a.updatedAt
            )
            FROM Account a
            JOIN a.customer c
            WHERE c.customerId = :customerId
              AND (LOWER(a.accountId) LIKE :pattern OR LOWER(c.fullName) LIKE :pattern)
            ORDER BY a.accountId ASC
            """)
    Page<AccountSummary> searchByCustomer(
            @Param("customerId") Long customerId,
            @Param("pattern") String pattern,
            Pageable pageable);

    @Query("""
            SELECT new com.banking.dto.AccountSummary(
                a.accountId, c.customerId, c.fullName, a.balance, a.currency, a.status, a.updatedAt
            )
            FROM Account a
            JOIN a.customer c
            WHERE c.customerId = :customerId
              AND a.status = :status
              AND (LOWER(a.accountId) LIKE :pattern OR LOWER(c.fullName) LIKE :pattern)
            ORDER BY a.accountId ASC
            """)
    Page<AccountSummary> searchByCustomerAndStatus(
            @Param("customerId") Long customerId,
            @Param("status") AccountStatus status,
            @Param("pattern") String pattern,
            Pageable pageable);
}
