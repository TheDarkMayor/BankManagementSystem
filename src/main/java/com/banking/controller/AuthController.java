package com.banking.controller;

import com.banking.dto.AuthUser;
import com.banking.dto.LoginRequest;
import com.banking.dto.LoginResponse;
import com.banking.security.AuthInterceptor;
import com.banking.security.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for authentication.
 *
 * POST /api/auth/login  — validates credentials and returns a signed bearer token.
 * GET  /api/auth/me     — returns the currently logged-in user's details.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    // Accepts username + password, returns a JWT-style HMAC token and user info.
    // This endpoint is excluded from the AuthInterceptor (no token needed to log in).
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request.username(), request.password()));
    }

    // Returns the authenticated user's profile (decoded from the bearer token).
    // Useful for the frontend to know the role and display name after login.
    @GetMapping("/me")
    public ResponseEntity<AuthUser> me(
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {
        return ResponseEntity.ok(user);
    }
}
