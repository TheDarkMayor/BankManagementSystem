package com.banking.repository;

import com.banking.entity.TransactionAudit;
import org.springframework.data.jpa.repository.JpaRepository;

// Repository for the "transaction_audit" table (execution thread, duration, and status).
public interface TransactionAuditRepository extends JpaRepository<TransactionAudit, Long> {}
