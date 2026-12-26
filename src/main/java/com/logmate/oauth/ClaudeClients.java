package com.logmate.oauth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.time.Duration;
import java.util.List;

/**
 * The only apps that may ask people for access to their diary.
 *
 * Claude introduces itself with a web address as its client_id. Anthropic publishes a small
 * document at that address with the places a person may be sent back to after they press Allow.
 * The two documents are copied here, so no login ever waits for another website, and an
 * unknown app is refused. If Anthropic changes a document, change it here too:
 * https://claude.com/docs/connectors/building/authentication.md
 */
@Configuration
class ClaudeClients {

    /** What a token allows. There is only one permission: use the diary of the person who said yes. */
    static final String SCOPE = "diary";

    static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);
    static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(30);

    @Bean
    RegisteredClientRepository registeredClients() {
        return new InMemoryRegisteredClientRepository(
                // Claude on the web, desktop and mobile
                client("claude", "https://claude.ai/oauth/mcp-oauth-client-metadata",
                        "https://claude.ai/api/mcp/auth_callback"),
                // Claude Code runs on the person's own computer and listens on a random port
                client("claude-code", "https://claude.ai/oauth/claude-code-client-metadata",
                        "http://localhost/callback", "http://127.0.0.1/callback"));
    }

    private static RegisteredClient client(String id, String clientId, String... redirectUris) {
        return RegisteredClient.withId(id)
                .clientId(clientId)
                .redirectUris(uris -> uris.addAll(List.of(redirectUris)))
                // Claude has no password of its own. PKCE replaces it: only the app that started
                // the sign-in can finish it.
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .scope(SCOPE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(true)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(ACCESS_TOKEN_LIFETIME)
                        .refreshTokenTimeToLive(REFRESH_TOKEN_LIFETIME)
                        .reuseRefreshTokens(false)   // every use gives a new one, and the old one dies
                        .build())
                .build();
    }
}
