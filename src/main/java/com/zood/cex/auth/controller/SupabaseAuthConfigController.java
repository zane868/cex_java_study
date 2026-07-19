package com.zood.cex.auth.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public final class SupabaseAuthConfigController {
    private final String supabaseUrl;
    private final String publishableKey;

    public SupabaseAuthConfigController(
            @Value("${app.supabase.url}") String supabaseUrl,
            @Value("${app.supabase.publishable-key:}") String publishableKey
    ) {
        this.supabaseUrl = supabaseUrl;
        this.publishableKey = publishableKey;
    }

    @GetMapping("/config")
    public SupabaseAuthConfig config() {
        if (publishableKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Supabase publishable key is not configured");
        }
        return new SupabaseAuthConfig(supabaseUrl, publishableKey);
    }

    public record SupabaseAuthConfig(String supabaseUrl, String publishableKey) {
    }
}
