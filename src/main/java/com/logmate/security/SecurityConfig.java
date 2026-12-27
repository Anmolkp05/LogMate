package com.logmate.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

/**
 * Who may open what. A filter chain is a list of checks that a request passes before
 * it reaches a controller. Spring uses the first chain whose path matches.
 *
 * DENY BY DEFAULT: the website chain lists the few open paths, and everything else needs
 * a login. An endpoint added later is locked until someone opens it on purpose.
 */
@Configuration
class SecurityConfig {

    /** The start page is also the login page. */
    private static final String LOGIN_PAGE = "/";

    /** Where Claude reads who gives out tokens for /mcp. The address is fixed by a standard (RFC 9728). */
    private static final String SIGN_IN_INFO = "/.well-known/oauth-protected-resource";

    /** Fail at startup with a clear message, not later when the first person tries to log in. */
    SecurityConfig(@Value("${spring.security.oauth2.client.registration.google.client-id}") String clientId,
                   @Value("${spring.security.oauth2.client.registration.google.client-secret}") String clientSecret) {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw new IllegalStateException("Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET. The README explains how to get them");
        }
    }

    /**
     * Claude's door: proof of identity is an access token from our own OAuth server (package oauth).
     * A website login does not open it, because STATELESS makes this chain ignore the session cookie.
     */
    @Bean
    @Order(1)
    SecurityFilterChain mcpChain(HttpSecurity http, JwtDecoder claudeTokens, RateLimitFilter claudeLimit,
                                 @Value("${logmate.url}") String url) throws Exception {
        // The 401 tells Claude where to read how to sign in. Without it Claude can't start.
        BearerTokenAuthenticationEntryPoint howToSignIn = new BearerTokenAuthenticationEntryPoint();
        howToSignIn.setResourceMetadataParameterResolver(request -> url + SIGN_IN_INFO + "/mcp");

        return http
                .securityMatcher("/mcp", "/mcp/**", SIGN_IN_INFO, SIGN_IN_INFO + "/mcp")
                .authorizeHttpRequests(paths -> paths
                        .requestMatchers("/mcp").hasAuthority("SCOPE_diary")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(tokens -> tokens
                        .jwt(jwt -> jwt.decoder(claudeTokens))
                        .authenticationEntryPoint(howToSignIn)
                        .protectedResourceMetadata(info -> info.protectedResourceMetadataCustomizer(answer -> answer
                                .resource(url + "/mcp")
                                .resourceName("LogMate")
                                .authorizationServer(url)
                                .scope("diary")
                                .tlsClientCertificateBoundAccessTokens(false))))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterAfter(claudeLimit, AuthorizationFilter.class)   // only real users are counted
                .csrf(AbstractHttpConfigurer::disable)   // CSRF abuses cookies, and this chain reads none
                .build();
    }

    /** The website and its REST API: proof of identity is the session cookie from a Google login. */
    @Bean
    @Order(3)
    SecurityFilterChain websiteChain(HttpSecurity http, LoginUserService loginUsers) throws Exception {
        return http
                .authorizeHttpRequests(paths -> paths
                        .requestMatchers(LOGIN_PAGE, "/favicon.ico", "/css/**", "/images/**", "/fonts/**",
                                "/actuator/health/**",  // Render and the keep-awake pinger
                                "/error")               // or every error would look like "please log in"
                        .permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        .loginPage(LOGIN_PAGE)
                        .userInfoEndpoint(google -> google.oidcUserService(loginUsers))
                        .successHandler(continueAfterLogin())
                        .failureUrl("/?error"))
                .logout(logout -> logout.logoutSuccessUrl(LOGIN_PAGE))
                // CSRF: another website could make a logged-in browser send us a write. The browser adds
                // our cookie by itself, so a write must also carry a token that other sites can't read.
                .csrf(CsrfConfigurer::spa)
                // Not logged in: a script gets a plain 401, a person gets the login page.
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                        .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint(LOGIN_PAGE),
                                AnyRequestMatcher.INSTANCE))
                // By default Spring starts a session for every visitor who opens a locked page, to send
                // them back there after login. Bots do that all day, and each session costs a database row.
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .build();
    }

    /**
     * After the login: back to connecting Claude if that is where the person came from, else the
     * dashboard. Only the OAuth chain remembers a page (see OAuthServerConfig).
     */
    private static SavedRequestAwareAuthenticationSuccessHandler continueAfterLogin() {
        SavedRequestAwareAuthenticationSuccessHandler handler = new SavedRequestAwareAuthenticationSuccessHandler();
        handler.setDefaultTargetUrl("/dashboard");
        return handler;
    }
}
