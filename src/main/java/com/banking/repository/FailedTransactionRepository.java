package com.banking.repository;

import com.banking.entity.FailedTransaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

// Repository for querying failure records used by the admin ledger view and dashboard summary.
public interface FailedTransactionRepository extends JpaRepository<FailedTransaction, Long> {

    // Fetches the most recent failures for the admin Failures tab
    List<FailedTransaction> findAllByOrderByFailedAtDesc(Pageable pageable);

    // Aggregates failure counts grouped by errorCategory for the dashboard chart/breakdown
    @Query("SELECT f.errorCategory, COUNT(f) FROM FailedTransaction f GROUP BY f.errorCategory ORDER BY COUNT(f) DESC")
    List<Object[]> countByErrorCategory();
}
