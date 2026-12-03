package com.banking.repository;

import com.banking.entity.BankTransaction;
import com.banking.enums.TransactionStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

// Repository for querying the immutable "bank_transaction" ledger table.
public interface BankTransactionRepository extends JpaRepository<BankTransaction, String> {

    // Checks whether a transactionId already exists (used in idempotency tests & checks)
    boolean existsByTransactionId(String transactionId);

    // Fetches all transactions where the given account is either sender or receiver, newest first
    List<BankTransaction> findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(
            String sourceAccountId, String destinationAccountId);

    // Fetches a page of the most recent ledger entries across all accounts
    List<BankTransaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    // Counts transactions by final status (e.g. SUCCESS vs FAILED) for dashboard KPIs
    long countByStatus(TransactionStatus status);
}
