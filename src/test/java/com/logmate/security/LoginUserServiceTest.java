package com.logmate.security;

import com.logmate.user.User;
import com.logmate.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** GoogleLoginTest covers normal logins. This covers the one case that needs exact timing. */
class LoginUserServiceTest {

    @Test
    void ifAnotherFirstLoginWinsTheRaceItsAccountIsUsed() {
        User winner = new User("Riya");
        ReflectionTestUtils.setField(winner, "id", 7L);
        UserService users = mock(UserService.class);
        when(users.findOrCreate("google", "google-1", "Riya"))
                .thenThrow(new DataIntegrityViolationException("duplicate key"))
                .thenReturn(winner);

        assertThat(new LoginUserService(users).loadUser(googleLogin()).getName()).isEqualTo("7");
    }

    private static OidcUserRequest googleLogin() {
        Instant now = Instant.now();
        var registration = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId("id").clientSecret("secret").userInfoUri(null).build();   // no profile call to Google
        return new OidcUserRequest(registration,
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token", now, now.plusSeconds(60)),
                new OidcIdToken("id-token", now, now.plusSeconds(60), Map.of("sub", "google-1", "name", "Riya")));
    }
}
