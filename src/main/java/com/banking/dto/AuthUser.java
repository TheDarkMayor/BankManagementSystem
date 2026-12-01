package com.banking.dto;

import com.banking.enums.UserRole;

public record AuthUser(
        String username,
        UserRole role,
        Long customerId,
        String fullName
) {}
