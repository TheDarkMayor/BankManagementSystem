package com.banking.dto;

// Response returned after a successful login.
// The frontend stores the token in localStorage and sends it as "Authorization: Bearer <token>"
// on every subsequent API request.
public record LoginResponse(
        String token,  // signed HMAC-SHA256 bearer token (valid for 24 hours)
        AuthUser user  // decoded user info (role, name, customerId) for the UI
) {}
