package com.logmate.user;

import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserServiceTest extends IntegrationTest {

    @Autowired
    UserService users;

    @Test
    void theSameLoginAlwaysFindsTheSameUser() {
        Long first = users.findOrCreate("google", "123", "Riya").getId();
        assertThat(users.findOrCreate("google", "123", "Another name").getId()).isEqualTo(first);
        assertThat(users.getById(first).getName()).isEqualTo("Riya");
    }

    @Test
    void theSameSubjectAtAnotherProviderIsAnotherPerson() {
        Long google = users.findOrCreate("google", "123", "Riya").getId();
        assertThat(users.findOrCreate("github", "123", "Riya").getId()).isNotEqualTo(google);
    }

    @Test
    void oddNamesAreMadeToFit() {
        assertThat(users.findOrCreate("google", "1", "x".repeat(500)).getName()).hasSize(100);
        assertThat(users.findOrCreate("google", "2", "   ").getName()).isEqualTo("New user");
        assertThat(users.findOrCreate("google", "3", null).getName()).isEqualTo("New user");
    }

    @Test
    void theDatabaseRefusesASecondUserForTheSameLogin() {
        // The last lock, for two first logins at the same moment. LoginUserService then looks the user up again.
        long riya = createUser("Riya");
        long arjun = createUser("Arjun");
        String sql = "INSERT INTO user_identities (user_id, provider, subject) VALUES (?, 'google', '123')";
        jdbc.update(sql, riya);
        assertThatThrownBy(() -> jdbc.update(sql, arjun)).isInstanceOf(DataIntegrityViolationException.class);
    }
}
