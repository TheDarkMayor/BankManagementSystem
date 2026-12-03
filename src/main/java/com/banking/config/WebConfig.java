package com.banking.config;

import com.banking.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// Registers the AuthInterceptor so it runs before every /api/** request.
// The login endpoint is excluded because the user doesn't have a token yet when logging in.
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")           // protect all API routes
                .excludePathPatterns("/api/auth/login"); // except the login endpoint itself
    }
}
