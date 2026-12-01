package com.banking.controller;

import com.banking.dto.AccountDetailResponse;
import com.banking.dto.AccountSummary;
import com.banking.dto.AuthUser;
import com.banking.entity.Account;
import com.banking.entity.BankTransaction;
import com.banking.enums.AccountStatus;
import com.banking.enums.UserRole;
import com.banking.exception.AccountNotFoundException;
import com.banking.repository.AccountRepository;
import com.banking.repository.BankTransactionRepository;
import com.banking.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;

    @GetMapping
    public ResponseEntity<List<AccountSummary>> listAccounts(
            @RequestParam(required = false) AccountStatus status,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {

        List<Account> source = user.role() == UserRole.ADMIN
                ? accountRepository.findAllWithCustomer()
                : accountRepository.findByCustomerIdWithCustomer(user.customerId());

        List<AccountSummary> accounts = source.stream()
                .filter(a -> status == null || a.getStatus() == status)
                .map(AccountSummary::from)
                .toList();
        return ResponseEntity.ok(accounts);
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountDetailResponse> getAccount(
            @PathVariable String accountId,
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {
        Account account = accountRepository.findByIdWithCustomer(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));

        if (user.role() == UserRole.CUSTOMER
                && !account.getCustomer().getCustomerId().equals(user.customerId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You do not have access to this account");
        }

        List<BankTransaction> history = transactionRepository
                .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(accountId, accountId)
                .stream()
                .limit(50)
                .toList();

        return ResponseEntity.ok(new AccountDetailResponse(AccountSummary.from(account), history));
    }
}
