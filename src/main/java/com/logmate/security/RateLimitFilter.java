package com.logmate.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.function.Function;

/** Answers 429 (Too Many Requests) when one caller sends more requests per minute than allowed. */
class RateLimitFilter extends OncePerRequestFilter {

    private final RequestMatcher limited;
    private final Function<HttpServletRequest, String> caller;
    private final CallCounter counter;

    RateLimitFilter(RequestMatcher limited, Function<HttpServletRequest, String> caller, CallCounter counter) {
        this.limited = limited;
        this.caller = caller;
        this.counter = counter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!limited.matches(request) || counter.allows(caller.apply(request))) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, "60");
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        // A person sees this text in the browser.
        response.getWriter().write("Too many requests to LogMate. Wait a minute and try again.");
    }
}
