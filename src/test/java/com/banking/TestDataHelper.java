package com.banking;

import com.banking.entity.Account;
import com.banking.entity.Customer;
import com.banking.enums.AccountStatus;
import com.banking.repository.AccountRepository;
import com.banking.repository.CustomerRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Component
public class TestDataHelper {

    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository  accountRepository;

    @Transactional
    public Account createAccount(String accountId, BigDecimal balance, AccountStatus status) {
        Customer customer = new Customer();
        customer.setNationalId("TEST-" + UUID.randomUUID().toString().substring(0, 15));
        customer.setFullName("Test Customer " + accountId);
        customerRepository.save(customer);

        Account account = new Account();
        account.setAccountId(accountId);
        account.setCustomer(customer);
        account.setBalance(balance);
        account.setCurrency("INR");
        account.setStatus(status);
        account.setVersion(0L);
        account.setCreatedAt(LocalDateTime.now());
        account.setUpdatedAt(LocalDateTime.now());
        return accountRepository.save(account);
    }

    @Transactional
    public Account createActiveAccount(String accountId, BigDecimal balance) {
        return createAccount(accountId, balance, AccountStatus.ACTIVE);
    }
}
