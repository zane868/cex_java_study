package com.zood.cex.auth.service;

import com.zood.cex.auth.domain.OAuthProvider;
import com.zood.cex.auth.vo.OAuthClientRegistration;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

public final class OAuthAuthorizationService {
    private final Map<OAuthProvider, OAuthClientRegistration> registrations;

    public OAuthAuthorizationService(Map<OAuthProvider, OAuthClientRegistration> registrations) {
        this.registrations = Map.copyOf(registrations);
    }

    public String authorizationUrl(OAuthProvider provider, String state) {
        OAuthClientRegistration registration = registrations.get(provider);
        if (registration == null) {
            throw new IllegalArgumentException("OAuth provider is not configured: " + provider);
        }
        Objects.requireNonNull(state, "state");

        return provider.authorizationEndpoint()
                + "?client_id=" + encode(registration.clientId())
                + "&redirect_uri=" + encode(registration.redirectUri().toString())
                + "&response_type=code"
                + "&scope=" + encode(provider.defaultScope())
                + "&state=" + encode(state);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
