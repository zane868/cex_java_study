package com.zood.cex.auth.controller;

import com.zood.cex.auth.domain.OAuthProvider;
import com.zood.cex.auth.service.OAuthAuthorizationService;

public final class AuthController {
    private final OAuthAuthorizationService authorizationService;

    public AuthController(OAuthAuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    public String oauthAuthorizationUrl(OAuthProvider provider, String state) {
        return authorizationService.authorizationUrl(provider, state);
    }
}
