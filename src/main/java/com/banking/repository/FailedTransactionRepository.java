package com.banking.repository;

import com.banking.entity.FailedTransaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FailedTransactionRepository extends JpaRepository<FailedTransaction, Long> {

    List<FailedTransaction> findAllByOrderByFailedAtDesc(Pageable pageable);

    @Query("SELECT f.errorCategory, COUNT(f) FROM FailedTransaction f GROUP BY f.errorCategory ORDER BY COUNT(f) DESC")
    List<Object[]> countByErrorCategory();
}
