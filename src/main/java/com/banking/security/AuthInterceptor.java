package com.banking.security;

import com.banking.dto.AuthUser;
import com.banking.enums.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Optional;

/**
 * Enforces bearer-token authentication on {@code /api/**} endpoints and
 * restricts administrative routes to users with {@link UserRole#ADMIN}.
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    public static final String AUTH_USER_ATTR = "authenticatedUser";

    private final AuthService authService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        // Allow CORS preflight and public login requests without a bearer token
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String path = request.getRequestURI();
        if (path.startsWith("/api/auth/login")) {
            return true;
        }

        String header = request.getHeader("Authorization");
        String token = (header != null && header.startsWith("Bearer ")) ? header.substring(7) : null;
        Optional<AuthUser> userOpt = authService.verifyToken(token);

        if (userOpt.isEmpty()) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "UNAUTHORIZED", "Authentication required");
            return false;
        }

        AuthUser user = userOpt.get();
        request.setAttribute(AUTH_USER_ATTR, user);

        if (requiresAdmin(path) && user.role() != UserRole.ADMIN) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN,
                    "FORBIDDEN", "Admin role required for this resource");
            return false;
        }

        return true;
    }

    private boolean requiresAdmin(String path) {
        return path.startsWith("/api/dashboard")
                || path.startsWith("/api/reports")
                || path.equals("/api/transactions/recent")
                || path.equals("/api/transactions/failures");
    }

    private void writeError(HttpServletResponse response, int status, String error, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(String.format(
                "{\"error\":\"%s\",\"message\":\"%s\"}", error, message));
    }
}
