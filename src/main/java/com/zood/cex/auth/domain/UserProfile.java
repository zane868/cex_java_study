package com.zood.cex.auth.domain;

import java.time.Instant;

public record UserProfile(
        long userId,
        OAuthProvider provider,
        String providerUserId,
        String email,
        String displayName,
        UserStatus status,
        Instant createdAt
) {
}
