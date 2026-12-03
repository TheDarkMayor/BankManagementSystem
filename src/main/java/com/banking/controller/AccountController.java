package com.banking.controller;

import com.banking.dto.AccountDetailResponse;
import com.banking.dto.AccountSummary;
import com.banking.dto.AuthUser;
import com.banking.dto.PagedResponse;
import com.banking.entity.Account;
import com.banking.entity.BankTransaction;
import com.banking.enums.AccountStatus;
import com.banking.enums.UserRole;
import com.banking.exception.AccountNotFoundException;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * REST controller for account-related endpoints.
 *
 * - ADMIN users can see all accounts.
 * - CUSTOMER users can only see their own accounts.
 */
@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;

    /**
     * GET /api/accounts
     * Returns a list of accounts. Admins get all accounts; customers get only their own.
     * An optional ?status=ACTIVE/INACTIVE/CLOSED filter can be applied.
     */
    @GetMapping
    public ResponseEntity<List<AccountSummary>> listAccounts(
            @RequestParam(required = false) AccountStatus status,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {

        // Load accounts based on the caller's role
        List<Account> source = user.role() == UserRole.ADMIN
                ? accountRepository.findAllWithCustomer()
                : accountRepository.findByCustomerIdWithCustomer(user.customerId());

        // Apply optional status filter and convert to lightweight summary DTOs
        List<AccountSummary> accounts = source.stream()
                .filter(a -> status == null || a.getStatus() == status)
                .map(AccountSummary::from)
                .toList();
        return ResponseEntity.ok(accounts);
    }

    /**
     * GET /api/accounts/search
     * Server-side paginated search for accounts by ID or customer name, with optional status filter.
     */
    @GetMapping("/search")
    public ResponseEntity<PagedResponse<AccountSummary>> searchAccounts(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) AccountStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {

        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Pageable pageable = PageRequest.of(safePage, safeSize);
        String pattern = q.isBlank() ? "%" : "%" + q.trim().toLowerCase() + "%";

        Page<AccountSummary> result;
        if (user.role() == UserRole.ADMIN) {
            result = (status == null)
                    ? accountRepository.searchAll(pattern, pageable)
                    : accountRepository.searchAllByStatus(status, pattern, pageable);
        } else {
            result = (status == null)
                    ? accountRepository.searchByCustomer(user.customerId(), pattern, pageable)
                    : accountRepository.searchByCustomerAndStatus(user.customerId(), status, pattern, pageable);
        }

        return ResponseEntity.ok(new PagedResponse<>(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        ));
    }

    /**
     * GET /api/accounts/{accountId}
     * Returns full account details plus the 50 most recent transactions.
     * Customers are blocked from viewing accounts they don't own (403 Forbidden).
     */

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountDetailResponse> getAccount(
            @PathVariable String accountId,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {

        Account account = accountRepository.findByIdWithCustomer(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));

        // Customers can only view their own accounts
        if (user.role() == UserRole.CUSTOMER
                && !account.getCustomer().getCustomerId().equals(user.customerId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You do not have access to this account");
        }

        // Fetch the 50 most recent transactions for this account (as source or destination)
        List<BankTransaction> history = transactionRepository
                .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(accountId, accountId)
                .stream()
                .limit(50)
                .toList();

        return ResponseEntity.ok(new AccountDetailResponse(AccountSummary.from(account), history));
    }
}
