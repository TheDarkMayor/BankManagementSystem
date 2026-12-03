package com.banking.repository;

import com.banking.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// Repository for looking up customer records during login and account seeding.
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    // Finds a customer by their unique national ID (used during customer login)
    Optional<Customer> findByNationalId(String nationalId);

    // Returns the first customer ordered by ID (used when logging in with the "customer" alias)
    Optional<Customer> findFirstByOrderByCustomerIdAsc();
}
