package com.banking.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

// Maps to the "customer" table storing customer identity and contact details.
@Entity
@Table(name = "customer")
@Getter @Setter @NoArgsConstructor
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "customer_id")
    private Long customerId; // auto-generated primary key

    @Column(name = "national_id", nullable = false, unique = true, length = 20)
    private String nationalId; // unique government ID (e.g. Aadhaar/PAN)

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName; // customer's full legal name

    @Column(length = 100)
    private String email;

    @Column(length = 15)
    private String phone;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }
}
