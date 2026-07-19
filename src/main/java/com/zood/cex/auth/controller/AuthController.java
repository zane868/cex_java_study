package com.zood.cex.auth.controller;

import com.zood.cex.auth.domain.OAuthProvider;
import com.zood.cex.auth.service.OAuthAuthorizationService;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class AuthController {
    private final OAuthAuthorizationService authorizationService;

    public String oauthAuthorizationUrl(OAuthProvider provider, String state) {
        return authorizationService.authorizationUrl(provider, state);
    }
}
