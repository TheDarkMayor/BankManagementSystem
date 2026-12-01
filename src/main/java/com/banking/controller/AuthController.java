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

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request.username(), request.password()));
    }

    @GetMapping("/me")
    public ResponseEntity<AuthUser> me(
            @RequestAttribute(AuthInterceptor.AUTH_USER_ATTR) AuthUser user) {
        return ResponseEntity.ok(user);
    }
}
