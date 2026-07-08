package com.zood.cex.auth.vo;

import com.zood.cex.auth.domain.OAuthProvider;

import java.net.URI;
import java.util.Objects;

public record OAuthClientRegistration(
        OAuthProvider provider,
        String clientId,
        URI redirectUri
) {
    public OAuthClientRegistration {
        Objects.requireNonNull(provider, "provider");
        requireText(clientId, "clientId");
        Objects.requireNonNull(redirectUri, "redirectUri");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
