package com.logmate.oauth;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;

import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Checks a sign-in request before anybody sees a page. Spring already checks the rest,
 * for example that the client is known and uses PKCE.
 */
class AuthorizationRequestRules implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

    private static final Pattern LOCALHOST_WITH_ANY_PORT = Pattern.compile("http://localhost(:\\d{1,5})?/callback");

    @Override
    public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        checkRedirectUri(context);
        checkScope(context);
    }

    /**
     * The one-time code is sent to the redirect address, so a wrong address would hand the diary to
     * a stranger. Spring compares it exactly, and lets the port differ only for 127.0.0.1.
     * Claude Code uses the name "localhost" with a random port, so that is allowed here too.
     */
    private static void checkRedirectUri(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        String asked = request.getRedirectUri();
        if (asked != null && LOCALHOST_WITH_ANY_PORT.matcher(asked).matches()
                && context.getRegisteredClient().getRedirectUris().contains("http://localhost/callback")) {
            return;
        }
        OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR.accept(context);
    }

    /** Spring skips the "Allow Claude?" page when no scope is asked for. So a scope is required. */
    private static void checkScope(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        if (!request.getScopes().equals(Set.of(ClaudeClients.SCOPE))) {
            throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                    new OAuth2Error(OAuth2ErrorCodes.INVALID_SCOPE, "Ask for the scope: " + ClaudeClients.SCOPE, null),
                    request);
        }
    }
}
