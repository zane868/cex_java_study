package com.zood.cex.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SecurityConfigTest {
    @Test
    void apiCorsConfigurationUsesExplicitOriginsAndRequiredOrderHeaders() {
        CorsConfiguration configuration = SecurityConfig.apiCorsConfiguration(
                "https://cex.zood.work, http://localhost:8000, https://cex.zood.work"
        );

        assertEquals(List.of("https://cex.zood.work", "http://localhost:8000"), configuration.getAllowedOrigins());
        assertEquals(List.of("GET", "POST", "OPTIONS"), configuration.getAllowedMethods());
        assertEquals(List.of("Authorization", "Content-Type", "Accept", "X-Requested-With"), configuration.getAllowedHeaders());
        assertFalse(Boolean.TRUE.equals(configuration.getAllowCredentials()));
        assertEquals(3600L, configuration.getMaxAge());
    }
}
