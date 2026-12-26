package com.logmate.security;

import com.logmate.user.User;
import com.logmate.user.UserService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * Runs after Google has confirmed who the person is. Spring has already checked the
 * signature, issuer, audience and expiry of Google's answer before this is called.
 *
 * Its job is to turn "a Google account" into "a LogMate user".
 */
@Service
class LoginUserService extends OidcUserService {

    private final UserService users;

    LoginUserService(UserService users) {
        this.users = users;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser google = super.loadUser(request);
        String provider = request.getClientRegistration().getRegistrationId();
        User user;
        try {
            user = users.findOrCreate(provider, google.getSubject(), google.getFullName());
        } catch (DataIntegrityViolationException ex) {
            // Two first logins at the same moment (a double click): the other one created
            // the account and the UNIQUE rule stopped this one. Now it can be found.
            user = users.findOrCreate(provider, google.getSubject(), google.getFullName());
        }
        return new LogMateUser(user.getId(), google);
    }
}
