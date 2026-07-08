package com.zood.cex.auth.security;

public record SupabaseUserPrincipal(
        String userId,
        String email,
        String role
) {
}
