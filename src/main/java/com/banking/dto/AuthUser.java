package com.banking.dto;

import com.banking.enums.UserRole;

// Represents the currently authenticated user, decoded from the bearer token.
// Stored as a request attribute by AuthInterceptor and injected into controllers.
public record AuthUser(
        String username,    // "admin" or the customer's ID string
        UserRole role,      // ADMIN or CUSTOMER
        Long customerId,    // null for ADMIN; the customer's DB ID for CUSTOMER
        String fullName     // display name shown in the UI
) {}
