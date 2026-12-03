package com.banking.dto;

import jakarta.validation.constraints.NotBlank;

// Request body for POST /api/auth/login.
// Both fields are required — Spring Validation rejects blank values before the controller runs.
public record LoginRequest(
        @NotBlank String username,
        @NotBlank String password
) {}
