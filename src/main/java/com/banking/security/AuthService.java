package com.banking.security;

import com.banking.dto.AuthUser;
import com.banking.dto.LoginResponse;
import com.banking.entity.Customer;
import com.banking.enums.UserRole;
import com.banking.repository.CustomerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Issues and verifies stateless HMAC-SHA256 bearer tokens for ADMIN and CUSTOMER sessions.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final long TOKEN_TTL_SECONDS = 86_400L; // 24 hours

    private final CustomerRepository customerRepository;
    private final ObjectMapper objectMapper;

    @Value("${banking.auth.admin-username:admin}")
    private String adminUsername;

    @Value("${banking.auth.admin-password:admin123}")
    private String adminPassword;

    @Value("${banking.auth.customer-password:customer123}")
    private String customerPassword;

    @Value("${banking.auth.secret:springwell-bank-dev-hmac-secret-2026-change-in-prod}")
    private String tokenSecret;

    private record TokenPayload(String username, UserRole role, Long customerId, String fullName, long exp) {}

    /**
     * Authenticates an admin or customer and returns a signed bearer token.
     */
    public LoginResponse login(String username, String password) {
        String trimmedUser = username == null ? "" : username.trim();

        if (adminUsername.equalsIgnoreCase(trimmedUser) && adminPassword.equals(password)) {
            AuthUser user = new AuthUser(adminUsername, UserRole.ADMIN, null, "System Administrator");
            return new LoginResponse(issueToken(user), user);
        }

        if (customerPassword.equals(password)) {
            Optional<Customer> customer = resolveCustomer(trimmedUser);
            if (customer.isPresent()) {
                Customer c = customer.get();
                AuthUser user = new AuthUser(
                        String.valueOf(c.getCustomerId()),
                        UserRole.CUSTOMER,
                        c.getCustomerId(),
                        c.getFullName()
                );
                return new LoginResponse(issueToken(user), user);
            }
        }

        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
    }

    /**
     * Validates a token's HMAC-SHA256 signature and expiration timestamp.
     * Uses constant-time comparison to prevent timing side-channel attacks.
     */
    public Optional<AuthUser> verifyToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        if (parts.length != 2) {
            return Optional.empty();
        }

        try {
            byte[] expectedSig = hmacSha256(parts[0]);
            byte[] actualSig = Base64.getUrlDecoder().decode(parts[1]);
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Optional.empty();
            }

            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[0]);
            TokenPayload payload = objectMapper.readValue(payloadBytes, TokenPayload.class);
            if (payload.exp() < Instant.now().getEpochSecond()) {
                return Optional.empty();
            }

            return Optional.of(new AuthUser(
                    payload.username(), payload.role(), payload.customerId(), payload.fullName()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private Optional<Customer> resolveCustomer(String identifier) {
        if ("customer".equalsIgnoreCase(identifier)) {
            return customerRepository.findFirstByOrderByCustomerIdAsc();
        }
        if (identifier.chars().allMatch(Character::isDigit) && !identifier.isEmpty()) {
            return customerRepository.findById(Long.parseLong(identifier));
        }
        return customerRepository.findByNationalId(identifier);
    }

    private String issueToken(AuthUser user) {
        try {
            TokenPayload payload = new TokenPayload(
                    user.username(),
                    user.role(),
                    user.customerId(),
                    user.fullName(),
                    Instant.now().getEpochSecond() + TOKEN_TTL_SECONDS
            );
            String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(payload));
            String sig = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(hmacSha256(encodedPayload));
            return encodedPayload + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to issue auth token", e);
        }
    }

    private byte[] hmacSha256(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(tokenSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }
}
