package com.banking.enums;

// Access roles used by AuthService and AuthInterceptor.
public enum UserRole {
    ADMIN,   // full access to dashboard, all accounts, and ledger/failure endpoints
    CUSTOMER // restricted to viewing and transacting on own accounts
}
