package com.logmate.user;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface UserIdentityRepository extends Repository<UserIdentity, Long> {

    UserIdentity save(UserIdentity identity);

    /** Loads the user in the same query, because the caller always needs it. */
    @EntityGraph(attributePaths = "user")
    Optional<UserIdentity> findByProviderAndSubject(String provider, String subject);
}
