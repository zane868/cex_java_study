package com.zood.cex.auth;

import com.zood.cex.auth.domain.OAuthProvider;
import com.zood.cex.auth.service.OAuthAuthorizationService;
import com.zood.cex.auth.vo.OAuthClientRegistration;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OAuthAuthorizationServiceTest {
    @Test
    void buildsGithubAuthorizationUrl() {
        OAuthAuthorizationService service = new OAuthAuthorizationService(Map.of(
                OAuthProvider.GITHUB,
                new OAuthClientRegistration(
                        OAuthProvider.GITHUB,
                        "github-client",
                        URI.create("https://cex.test/oauth/github/callback")
                )
        ));

        String url = service.authorizationUrl(OAuthProvider.GITHUB, "state-1");

        assertTrue(url.startsWith("https://github.com/login/oauth/authorize"));
        assertTrue(url.contains("client_id=github-client"));
        assertTrue(url.contains("scope=read%3Auser+user%3Aemail"));
        assertTrue(url.contains("state=state-1"));
    }
}
