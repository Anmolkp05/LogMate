package com.logmate.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Reads the user id from the login that Spring Security has already checked.
 *
 * SecurityConfig stops visitors before they get here. If one ever slips through,
 * this throws instead of guessing a user, so no data can leak.
 */
@Component
class LoggedInUser implements CurrentUser {

    @Override
    public Long id() {
        Authentication login = SecurityContextHolder.getContext().getAuthentication();
        if (login == null || !login.isAuthenticated() || login instanceof AnonymousAuthenticationToken) {
            throw new IllegalStateException("Private data was requested without a login");
        }
        return Long.valueOf(login.getName());
    }
}
