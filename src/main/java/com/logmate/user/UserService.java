package com.logmate.user;

import com.logmate.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final int MAX_NAME_LENGTH = 100;   // same as users.name

    private final UserRepository users;
    private final UserIdentityRepository identities;

    public UserService(UserRepository users, UserIdentityRepository identities) {
        this.users = users;
        this.identities = identities;
    }

    @Transactional(readOnly = true)
    public User getById(Long id) {
        return users.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    /**
     * Finds the person behind a login, or creates their account on the first login.
     *
     * The name is only used for a new account. Later logins never overwrite it,
     * because the person may have changed it in LogMate.
     */
    @Transactional
    public User findOrCreate(String provider, String subject, String name) {
        return identities.findByProviderAndSubject(provider, subject)
                .map(UserIdentity::getUser)
                .orElseGet(() -> {
                    User user = users.save(new User(cleanName(name)));
                    identities.save(new UserIdentity(user, provider, subject));
                    return user;
                });
    }

    /** Google may send no name, or one longer than our column. Neither should block a login. */
    private static String cleanName(String name) {
        if (name == null || name.isBlank()) {
            return "New user";
        }
        String clean = name.strip();
        return clean.length() <= MAX_NAME_LENGTH ? clean : clean.substring(0, MAX_NAME_LENGTH);
    }
}
