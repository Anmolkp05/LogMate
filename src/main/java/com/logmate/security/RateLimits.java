package com.logmate.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.time.Clock;

/**
 * How often one caller may knock. This keeps one runaway script, or a Claude stuck in a loop,
 * from using up the small free server for everybody.
 */
@Configuration
class RateLimits {

    /**
     * Sign-ins are counted per IP address, because at that point nobody has said who they are.
     * These are the requests that write a row or check a secret. One normal sign-in uses about five.
     */
    private static final RequestMatcher SIGN_IN = new OrRequestMatcher(
            path("/oauth2/authorization/*"),   // "Sign in with Google" was pressed
            path("/oauth2/authorize"),         // Claude asks for access
            path("/oauth2/token"));            // Claude swaps a code or a refresh token

    /** Runs just before Spring Security, so a blocked request never reaches it or the database. */
    @Bean
    FilterRegistrationBean<RateLimitFilter> signInLimit(
            @Value("${logmate.limits.sign-ins-per-minute}") int max,
            @Value("${logmate.limits.client-ip-header}") String ipHeader) {
        var filter = new RateLimitFilter(SIGN_IN, request -> ipAddress(request, ipHeader),
                new CallCounter(max, Clock.systemUTC()));
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1);
        return registration;
    }

    /** SecurityConfig puts this one into the MCP chain, after the token check, so the user is known. */
    @Bean
    RateLimitFilter claudeLimit(@Value("${logmate.limits.claude-calls-per-minute}") int max, CurrentUser currentUser) {
        return new RateLimitFilter(AnyRequestMatcher.INSTANCE, request -> String.valueOf(currentUser.id()),
                new CallCounter(max, Clock.systemUTC()));
    }

    /** Spring Boot runs every filter bean on all requests. This one must only run inside the MCP chain. */
    @Bean
    FilterRegistrationBean<RateLimitFilter> claudeLimitOnlyInItsChain(RateLimitFilter claudeLimit) {
        var registration = new FilterRegistrationBean<>(claudeLimit);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * On Render every request arrives through a proxy, which writes the visitor's address in a header.
     * The usual X-Forwarded-For is not safe for this: a visitor can send their own, and Render keeps it
     * in front. The header in the prod settings is written by the proxy itself.
     */
    private static String ipAddress(HttpServletRequest request, String ipHeader) {
        String fromProxy = ipHeader.isEmpty() ? null : request.getHeader(ipHeader);
        return fromProxy != null ? fromProxy : request.getRemoteAddr();
    }

    private static RequestMatcher path(String pattern) {
        return PathPatternRequestMatcher.withDefaults().matcher(pattern);
    }
}
