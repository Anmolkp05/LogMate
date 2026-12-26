package com.logmate.oauth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadata;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.util.List;

/**
 * LogMate as an OAuth server. For our website, Google answers "who is this person?".
 * For Claude, LogMate answers "may this app use the person's diary?".
 *
 *   1. Claude reads /.well-known/oauth-authorization-server to learn our addresses.
 *   2. The browser opens /oauth2/authorize. The person logs in and presses Allow.
 *   3. The browser goes back to Claude with a one-time code.
 *   4. Claude swaps the code for tokens at /oauth2/token.
 */
@Configuration
@EnableScheduling
class OAuthServerConfig {

    /** Only these addresses. Spring offers more (device login, token lookup...), and nobody needs them. */
    private static final String[] PATHS =
            {"/oauth2/authorize", "/oauth2/token", "/.well-known/oauth-authorization-server"};

    @Bean
    AuthorizationServerSettings authorizationServerSettings(@Value("${logmate.url}") String url) {
        return AuthorizationServerSettings.builder().issuer(url).build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain oauthServerChain(HttpSecurity http, RegisteredClientRepository clients) throws Exception {
        // After the login, continue here instead of on the dashboard. Only this chain remembers a page:
        // it first checks that the request comes from Claude, so bots don't fill the session table.
        HttpSessionRequestCache rememberPage = new HttpSessionRequestCache();
        rememberPage.setMatchingRequestParameterName(null);
        rememberPage.setRequestMatcher(PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.GET, "/oauth2/authorize"));

        return http
                .securityMatcher(PATHS)
                .oauth2AuthorizationServer(server -> server
                        .authorizationEndpoint(authorize -> authorize
                                .consentPage(ConsentController.PATH)
                                .authenticationProviders(providers -> providers.stream()
                                        .filter(OAuth2AuthorizationCodeRequestAuthenticationProvider.class::isInstance)
                                        .map(OAuth2AuthorizationCodeRequestAuthenticationProvider.class::cast)
                                        .forEach(p -> p.setAuthenticationValidator(new AuthorizationRequestRules()))))
                        .clientAuthentication(client -> client
                                .authenticationConverter(RefreshRequest.CONVERTER)
                                .authenticationProvider(new RefreshRequest.Provider(clients)))
                        .authorizationServerMetadataEndpoint(metadata -> metadata
                                .authorizationServerMetadataCustomizer(OAuthServerConfig::describeForClaude)))
                .authorizeHttpRequests(paths -> paths.anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/")))
                .requestCache(cache -> cache.requestCache(rememberPage))
                .build();
    }

    /** Spring's description lists everything the library can do. Claude should only see what works here. */
    private static void describeForClaude(OAuth2AuthorizationServerMetadata.Builder metadata) {
        metadata
                // Claude needs both of these lines, or it tries to register itself and fails.
                .claim("client_id_metadata_document_supported", true)
                .tokenEndpointAuthenticationMethods(methods -> replace(methods, "none"))
                .grantTypes(types -> replace(types, "authorization_code", "refresh_token"))
                .scope(ClaudeClients.SCOPE)
                .claims(all -> all.keySet().removeIf(name -> name.startsWith("introspection_")
                        || name.startsWith("revocation_") || name.startsWith("dpop_")
                        || name.startsWith("tls_") || name.equals("jwks_uri")));
    }

    private static void replace(List<String> list, String... values) {
        list.clear();
        list.addAll(List.of(values));
    }
}
