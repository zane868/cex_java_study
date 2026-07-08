package com.zood.cex.auth.domain;

public enum OAuthProvider {
    GITHUB("https://github.com/login/oauth/authorize", "read:user user:email"),
    GOOGLE("https://accounts.google.com/o/oauth2/v2/auth", "openid email profile");

    private final String authorizationEndpoint;
    private final String defaultScope;

    OAuthProvider(String authorizationEndpoint, String defaultScope) {
        this.authorizationEndpoint = authorizationEndpoint;
        this.defaultScope = defaultScope;
    }

    public String authorizationEndpoint() {
        return authorizationEndpoint;
    }

    public String defaultScope() {
        return defaultScope;
    }
}
