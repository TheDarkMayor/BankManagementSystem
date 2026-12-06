package com.banking.repository;

import com.banking.entity.TransactionAudit;
import org.springframework.data.jpa.repository.JpaRepository;

// Repository for the "transaction_audit" table.
// Each row records execution metadata for a processed transaction:
//   - which worker thread handled it
//   - how long it took (duration_ms)
//   - whether it succeeded or failed (execution_status)
public interface TransactionAuditRepository extends JpaRepository<TransactionAudit, Long> {}
