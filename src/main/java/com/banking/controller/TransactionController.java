package com.banking.controller;

import com.banking.dto.AuthUser;
import com.banking.dto.TransactionRequest;
import com.banking.dto.TransactionResult;
import com.banking.entity.Account;
import com.banking.entity.BankTransaction;
import com.banking.entity.FailedTransaction;
import com.banking.enums.TransactionType;
import com.banking.enums.UserRole;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.repository.FailedTransactionRepository;
import com.banking.security.AuthInterceptor;
import com.banking.service.BankingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * REST controller for submitting transactions and querying the ledger.
 *
 * POST /api/transactions          — submit a DEPOSIT, WITHDRAWAL, or TRANSFER
 * GET  /api/transactions/recent   — last N successful transactions (admin only)
 * GET  /api/transactions/failures — last N failed transactions (admin only)
 */
@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
@Slf4j
public class TransactionController {

    private final BankingService bankingService;
    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final FailedTransactionRepository failedTxnRepository;

    /**
     * POST /api/transactions
     * Submits a transaction. Customers are only allowed to act on their own accounts.
     */
    @PostMapping
    public ResponseEntity<TransactionResult> process(
            @Valid @RequestBody TransactionRequest request,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {

        // Customers cannot transact on accounts they don't own
        if (user.role() == UserRole.CUSTOMER) {
            enforceCustomerOwnership(request, user);
        }

        TransactionResult result = bankingService.processTransaction(request);
        return ResponseEntity.ok(result);
    }

    /**
     * Checks that a CUSTOMER is only operating on their own account.
     * - For DEPOSIT: checks the destination account.
     * - For WITHDRAWAL/TRANSFER: checks the source account.
     * If the account doesn't exist yet, we let BankingService handle the 404 uniformly.
     */
    private void enforceCustomerOwnership(TransactionRequest request, AuthUser user) {
        String ownedAccountId = request.type() == TransactionType.DEPOSIT
                ? request.destinationAccountId()
                : request.sourceAccountId();

        if (ownedAccountId != null && !ownedAccountId.isBlank()) {
            Account account = accountRepository.findByIdWithCustomer(ownedAccountId).orElse(null);
            if (account != null && !account.getCustomer().getCustomerId().equals(user.customerId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Customers can only transact on their own accounts");
            }
        }
    }

    /**
     * GET /api/transactions/recent?limit=50
     * Returns the most recent ledger entries. Limit is clamped between 1 and 200.
     * Admin only (enforced by AuthInterceptor).
     */
    @GetMapping("/recent")
    public ResponseEntity<List<BankTransaction>> getRecent(
            @RequestParam(defaultValue = "50") int limit) {
        int clamped = Math.max(1, Math.min(limit, 200));
        return ResponseEntity.ok(
                transactionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, clamped)));
    }

    /**
     * GET /api/transactions/failures?limit=50
     * Returns the most recent failed transaction records. Admin only.
     */
    @GetMapping("/failures")
    public ResponseEntity<List<FailedTransaction>> getFailures(
            @RequestParam(defaultValue = "50") int limit) {
        int clamped = Math.max(1, Math.min(limit, 200));
        return ResponseEntity.ok(
                failedTxnRepository.findAllByOrderByFailedAtDesc(PageRequest.of(0, clamped)));
    }
}
