package com.logmate.security;

import com.logmate.user.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * TEMPORARY: there is no login yet, so every request with the API key works for one fixed owner.
 * When accounts are added, this class is replaced by one that reads the login or the OAuth token.
 * Nothing else has to change, because the rest of the code only knows the CurrentUser interface.
 */
@Component
class FixedOwnerCurrentUser implements CurrentUser {

    private final UserService users;
    private final String ownerUsername;

    FixedOwnerCurrentUser(UserService users, @Value("${logmate.owner-username}") String ownerUsername) {
        this.users = users;
        this.ownerUsername = ownerUsername;
    }

    @Override
    public Long id() {
        return users.getByUsername(ownerUsername).getId();
    }
}
