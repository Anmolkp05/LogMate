package com.logmate.security;

import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * The logged-in person, as kept in their session.
 *
 * getName() returns LogMate's own user id, not Google's. Claude's tokens will carry the
 * same id as their name, so CurrentUser can read both in the same way.
 */
class LogMateUser extends DefaultOidcUser {

    private static final long serialVersionUID = 1L;   // sessions are stored as serialized objects

    private final String userId;

    LogMateUser(Long userId, OidcUser google) {
        super(google.getAuthorities(), google.getIdToken());
        this.userId = String.valueOf(userId);
    }

    @Override
    public String getName() {
        return userId;
    }
}
