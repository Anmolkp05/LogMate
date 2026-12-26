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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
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

    /** Fail at startup with a clear message, not later when the first person tries to log in. */
    SecurityConfig(@Value("${spring.security.oauth2.client.registration.google.client-id}") String clientId,
                   @Value("${spring.security.oauth2.client.registration.google.client-secret}") String clientSecret) {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw new IllegalStateException("Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET. The README explains how to get them");
        }
    }

    /**
     * Claude's door. It is closed for now: Claude will prove who it speaks for with an
     * OAuth token, and until those tokens exist nobody gets in. A website login does not
     * open it either, because STATELESS makes this chain ignore the session cookie.
     */
    @Bean
    @Order(1)
    SecurityFilterChain mcpChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/mcp", "/mcp/**")
                .authorizeHttpRequests(paths -> paths.anyRequest().denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)   // CSRF abuses cookies, and this chain reads none
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .build();
    }

    /** The website and its REST API: proof of identity is the session cookie from a Google login. */
    @Bean
    @Order(2)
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
                        .defaultSuccessUrl("/dashboard", true)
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
}
