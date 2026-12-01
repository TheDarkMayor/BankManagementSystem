package com.banking.dto;

public record LoginResponse(
        String token,
        AuthUser user
) {}
